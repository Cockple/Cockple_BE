package umc.cockple.demo.domain.bookmark.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import umc.cockple.demo.domain.bookmark.converter.BookmarkConverter;
import umc.cockple.demo.domain.bookmark.domain.ExerciseBookmark;
import umc.cockple.demo.domain.bookmark.domain.PartyBookmark;
import umc.cockple.demo.domain.bookmark.dto.GetAllExerciseBookmarksResponseDTO;
import umc.cockple.demo.domain.bookmark.dto.GetAllPartyBookmarkResponseDTO;
import umc.cockple.demo.domain.bookmark.repository.ExerciseBookmarkRepository;
import umc.cockple.demo.domain.bookmark.repository.PartyBookmarkRepository;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.domain.ExerciseClock;
import umc.cockple.demo.domain.exercise.service.query.lookup.ExerciseParticipantCountLookupService;
import umc.cockple.demo.domain.file.service.FileService;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.member.exception.MemberErrorCode;
import umc.cockple.demo.domain.member.exception.MemberException;
import umc.cockple.demo.domain.exercise.repository.ExerciseParticipationRepository;
import umc.cockple.demo.domain.member.repository.MemberPartyRepository;
import umc.cockple.demo.domain.member.repository.MemberRepository;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.domain.party.domain.PartyImg;
import umc.cockple.demo.domain.party.enums.ActivityTime;
import umc.cockple.demo.domain.bookmark.enums.BookmarkedExerciseOrderType;
import umc.cockple.demo.domain.party.enums.PartyOrderType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class BookmarkQueryService {

    private final ExerciseBookmarkRepository exerciseBookmarkRepository;
    private final PartyBookmarkRepository partyBookmarkRepository;
    private final MemberPartyRepository memberPartyRepository;
    private final ExerciseParticipationRepository exerciseParticipationRepository;
    private final ExerciseParticipantCountLookupService exerciseParticipantCountLookupService;
    private final MemberRepository memberRepository;
    private final BookmarkConverter bookmarkConverter;
    private final FileService fileService;

    public List<GetAllExerciseBookmarksResponseDTO> getAllExerciseBookmarks(Long memberId, BookmarkedExerciseOrderType orderType) {
        // 회원 조회하기
        Member member = findByMemberId(memberId);

        // 찜한 운동 가져오기
        List<ExerciseBookmark> bookmarks = exerciseBookmarkRepository.findAllByMemberWithDetails(member);

        // orderType에 따른 정렬
        Comparator<ExerciseBookmark> comparator = Comparator.comparing(ExerciseBookmark::getCreatedAt);
        if (orderType == BookmarkedExerciseOrderType.LATEST) comparator = comparator.reversed();
        bookmarks.sort(comparator);

        // include 정보 미리 조회
        List<Long> partyIds = bookmarks.stream().map(b -> b.getExercise().getParty().getId()).toList();
        List<Long> exerciseIds = bookmarks.stream().map(b -> b.getExercise().getId()).toList();

        Set<Long> myParties = new HashSet<>(memberPartyRepository.findAllPartyIdsByMemberAndPartyIds(memberId, partyIds));
        Set<Long> myExercises = new HashSet<>(exerciseParticipationRepository.findAllExerciseIdsByMemberAndExerciseIds(memberId, exerciseIds));

        // exercise 도메인의 공통 참여 인원수 조회 로직 사용 (N+1 제거)
        Map<Long, Integer> nowCntByExerciseId = exerciseParticipantCountLookupService
                .getParticipantCountsByExerciseIds(exerciseIds);

        // bookmark -> dto 변환
        return bookmarks.stream()
                .map(bookmark -> {
                    Long exerciseId = bookmark.getExercise().getId();
                    boolean includeParty = myParties.contains(bookmark.getExercise().getParty().getId());
                    boolean includeExercise = myExercises.contains(exerciseId);
                    int nowMemberCnt = nowCntByExerciseId.getOrDefault(exerciseId, 0);
                    return bookmarkConverter.exerciseBookmarkToDTO(bookmark, includeParty, includeExercise, nowMemberCnt);
                })
                .toList();
    }

    public List<GetAllPartyBookmarkResponseDTO> getAllPartyBookmarks(Long memberId, PartyOrderType orderType) {
        // 회원 조회하기
        Member member = findByMemberId(memberId);

        // 찜한 모임 가져오기
        List<PartyBookmark> bookmarks = partyBookmarkRepository.findAllByMemberWithParty(member);

        // orderType에 따른 정렬
        Comparator<PartyBookmark> comparator = switch (orderType) {
            case EXERCISE_COUNT ->
                    Comparator.comparingInt((PartyBookmark b) -> b.getParty().getExerciseCount()).reversed();
            case LATEST ->
                    Comparator.comparing(PartyBookmark::getCreatedAt).reversed();
            default ->
                    Comparator.comparing(PartyBookmark::getCreatedAt);
        };

        bookmarks.sort(comparator);

        return bookmarks.stream()
                 .map(bookmark -> {
                     // 가장 가까운 시일에 진행하는 운동 찾기
                     Exercise exercise = latestExercise(bookmark.getParty()).orElse(null);
                     ActivityTime activityTime = makeActiveTime(exercise);
                     String imgUrl = getImageUrl(bookmark.getParty().getPartyImg());
                     return bookmarkConverter.partyBookmarkToDTO(bookmark, exercise, activityTime, imgUrl);
                 })
                .toList();
    }

    private Member findByMemberId(Long memberId) {
        return memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberException(MemberErrorCode.MEMBER_NOT_FOUND));
    }

    private Optional<Exercise> latestExercise(Party party) {
        LocalDateTime now = ExerciseClock.now();
        LocalDate today = now.toLocalDate();
        LocalTime nowTime = now.toLocalTime();

        return party.getExercises().stream()
                .filter(exercise ->
                        exercise.getDate().isAfter(today) ||
                                (exercise.getDate().isEqual(today) && exercise.getStartTime().isAfter(nowTime))
                )
                .min(Comparator.comparing(Exercise::getDate)
                        .thenComparing(Exercise::getStartTime));
    }

    private ActivityTime makeActiveTime(Exercise exercise) {
        if (exercise == null) return null;
        LocalTime time = exercise.getStartTime();

        if (time.isBefore(LocalTime.of(12, 0))) return ActivityTime.MORNING;
        return ActivityTime.AFTERNOON;
    }

    private String getImageUrl(PartyImg partyImg) {
        if (partyImg != null && partyImg.getImgKey() != null && !partyImg.getImgKey().isBlank()) {
            return fileService.getUrlFromKey(partyImg.getImgKey());
        }
        return null;
    }

}
