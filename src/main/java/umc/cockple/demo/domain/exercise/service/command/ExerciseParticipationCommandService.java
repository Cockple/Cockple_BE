package umc.cockple.demo.domain.exercise.service.command;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.domain.Guest;
import umc.cockple.demo.domain.exercise.enums.ExerciseMemberShipStatus;
import umc.cockple.demo.domain.exercise.events.ExerciseJoinedEvent;
import umc.cockple.demo.domain.exercise.repository.GuestRepository;
import umc.cockple.demo.domain.exercise.service.ExerciseValidator;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService.ParticipantKey;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService.PromotionCandidate;
import umc.cockple.demo.domain.exercise.service.ExerciseGameAssignmentValidator;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCancelByManagerCommand;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseCancelResult;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseJoinResult;
import umc.cockple.demo.domain.exercise.service.support.publisher.GameBoardRosterEventPublisher;
import umc.cockple.demo.domain.exercise.service.support.reader.ExerciseParticipationReader;
import umc.cockple.demo.domain.exercise.service.support.reader.ExerciseReader;
import umc.cockple.demo.domain.exercise.service.support.reader.GuestReader;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.exercise.domain.ExerciseParticipation;
import umc.cockple.demo.domain.exercise.exception.ExerciseErrorCode;
import umc.cockple.demo.domain.exercise.exception.ExerciseException;
import umc.cockple.demo.domain.exercise.repository.ExerciseParticipationRepository;
import umc.cockple.demo.domain.member.service.query.lookup.MemberLookupService;
import umc.cockple.demo.domain.member.service.query.lookup.MemberPartyLookupService;
import umc.cockple.demo.domain.party.domain.Party;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class ExerciseParticipationCommandService {

    private static final String MEMBER_EXERCISE_UNIQUE_CONSTRAINT =
            "uk_member_exercise_exercise_member";
    private static final String GAME_BOARD_MEMBER_UNIQUE_CONSTRAINT =
            "uk_game_board_member_board_member";

    private final ExerciseParticipationRepository exerciseParticipationRepository;
    private final GuestRepository guestRepository;
    private final ExerciseReader exerciseReader;
    private final GuestReader guestReader;
    private final ExerciseParticipationReader exerciseParticipationReader;
    private final MemberLookupService memberLookupService;
    private final MemberPartyLookupService memberPartyLookupService;
    private final ApplicationEventPublisher eventPublisher;
    private final GameBoardRosterEventPublisher rosterEventPublisher;

    private final ExerciseValidator exerciseValidator;
    private final ExerciseGameAssignmentValidator exerciseGameAssignmentValidator;
    private final ExerciseWaitingPromotionService waitingPromotionService;

    public ExerciseJoinResult joinExercise(Long exerciseId, Long memberId) {
        log.info("운동 신청 시작 - exerciseId: {}, memberId: {}", exerciseId, memberId);

        exerciseReader.findByIdForUpdateOrThrow(exerciseId);
        Exercise exercise = exerciseReader.findByIdWithPartyLevelsOrThrow(exerciseId);
        Member member = memberLookupService.findByIdOrThrow(memberId);

        exerciseValidator.validateJoinExercise(exercise, member);

        boolean isPartyMember = memberPartyLookupService.isPartyMember(exercise.getParty(), member);
        ExerciseMemberShipStatus membershipStatus = ExerciseMemberShipStatus.ofParticipant(isPartyMember);
        ExerciseParticipation exerciseParticipation = exercise.addParticipation(member, membershipStatus);

        ExerciseParticipation savedExerciseParticipation = saveParticipation(exerciseParticipation);
        publishExerciseJoined(exercise, member);
        rosterEventPublisher.publishMembersChanged(exercise, memberId);

        log.info("운동 신청 종료 - exerciseParticipationId: {}, isPartyMember : {}"
                , savedExerciseParticipation.getId(), isPartyMember);

        return new ExerciseJoinResult(
                savedExerciseParticipation.getId(), savedExerciseParticipation.getCreatedAt(), exercise.getNowCapacity());
    }

    private ExerciseParticipation saveParticipation(ExerciseParticipation exerciseParticipation) {
        try {
            return exerciseParticipationRepository.saveAndFlush(exerciseParticipation);
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateParticipation(exception)) {
                throw new ExerciseException(ExerciseErrorCode.ALREADY_JOINED_EXERCISE);
            }
            throw exception;
        }
    }

    private boolean isDuplicateParticipation(Throwable exception) {
        for (Throwable cause = exception;
             cause != null && cause != cause.getCause();
             cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException constraintViolation
                    && isParticipationConstraint(constraintViolation.getConstraintName())) {
                return true;
            }

            if (isParticipationConstraint(cause.getMessage())) {
                return true;
            }
        }
        return false;
    }

    private boolean isParticipationConstraint(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.toLowerCase();
        return normalized.contains(MEMBER_EXERCISE_UNIQUE_CONSTRAINT)
                || normalized.contains(GAME_BOARD_MEMBER_UNIQUE_CONSTRAINT);
    }

    public ExerciseCancelResult cancelParticipation(Long exerciseId, Long memberId) {
        log.info("운동 참여 취소 시작 - exerciseId: {}, memberId: {}", exerciseId, memberId);

        Exercise exercise = exerciseReader.findByIdForUpdateOrThrow(exerciseId);
        Member member = memberLookupService.findByIdOrThrow(memberId);
        ExerciseParticipation exerciseParticipation = exerciseParticipationReader.findExerciseParticipationOrThrow(exercise, member);
        exerciseValidator.validateCancelParticipation(exercise);
        exerciseGameAssignmentValidator.validateMemberCancellation(
                exercise.getGameBoard().getId(), member.getId());

        Optional<PromotionCandidate> promotionCandidate = waitingPromotionService.findPromotionCandidate(
                exercise, new ParticipantKey(false, memberId));
        boolean rosterRemoved = exercise.removeParticipation(exerciseParticipation);

        exerciseParticipationRepository.delete(exerciseParticipation);
        waitingPromotionService.settleCancellation(exercise, promotionCandidate, rosterRemoved, memberId);

        log.info("운동 참여 취소 완료 - exerciseId: {}, memberId: {}, 현재 참여자 수: {}",
                exercise.getId(), member.getId(), exercise.getNowCapacity());

        return new ExerciseCancelResult(member.getDisplayName(), exercise.getNowCapacity());
    }

    public ExerciseCancelResult cancelParticipationByManager(
            Long exerciseId, Long participantId, Long managerId, ExerciseCancelByManagerCommand command) {
        log.info("매니저에 의한 운동 참여 취소 시작 - exerciseId: {}, participantId: {}, memberId: {}",
                exerciseId, participantId, managerId);

        Exercise exercise = exerciseReader.findByIdForUpdateOrThrow(exerciseId);
        Member manager = memberLookupService.findByIdOrThrow(managerId);

        exerciseValidator.validateCancelCommonParticipationByManager(exercise, manager);

        Optional<PromotionCandidate> promotionCandidate = waitingPromotionService.findPromotionCandidate(
                exercise, new ParticipantKey(command.guest(), participantId));
        ParticipantRemoval removal = executeParticipantCancellation(exercise, participantId, command);
        waitingPromotionService.settleCancellation(
                exercise, promotionCandidate, removal.rosterRemoved(), managerId);

        log.info("매니저에 의한 운동 참여 취소 완료 - exerciseId: {}, participantId: {}, 현재 참여자 수: {}",
                exercise.getId(), participantId, exercise.getNowCapacity());

        return removal.result();
    }

    // ========== 비즈니스 메서드 ============

    private ParticipantRemoval executeParticipantCancellation(
            Exercise exercise, Long participantId, ExerciseCancelByManagerCommand command) {
        if(command.guest()){
            log.info("게스트 참여 취소 실행 - participantId: {}", participantId);
            return cancelGuestParticipation(exercise, participantId);
        }

        log.info("멤버 참여 취소 실행 - participantId: {}", participantId);
        return cancelMemberParticipation(exercise, participantId);
    }

    private ParticipantRemoval cancelGuestParticipation(Exercise exercise, Long participantId) {
        Guest guest = guestReader.findByIdOrThrow(participantId);
        exerciseValidator.validateCancelGuestParticipationByManager(guest, exercise);
        exerciseGameAssignmentValidator.validateGuestCancellation(
                exercise.getGameBoard().getId(), guest.getId());

        boolean rosterRemoved = exercise.removeGuest(guest);

        guestRepository.delete(guest);

        return new ParticipantRemoval(
                new ExerciseCancelResult(guest.getGuestName(), exercise.getNowCapacity()), rosterRemoved);
    }

    private ParticipantRemoval cancelMemberParticipation(Exercise exercise, Long participantId) {
        Member participant = memberLookupService.findByIdOrThrow(participantId);
        ExerciseParticipation exerciseParticipation = exerciseParticipationReader.findExerciseParticipationOrThrow(exercise, participant);
        exerciseGameAssignmentValidator.validateMemberCancellation(
                exercise.getGameBoard().getId(), participant.getId());

        boolean rosterRemoved = exercise.removeParticipation(exerciseParticipation);

        exerciseParticipationRepository.delete(exerciseParticipation);

        return new ParticipantRemoval(
                new ExerciseCancelResult(participant.getDisplayName(), exercise.getNowCapacity()), rosterRemoved);
    }

    private void publishExerciseJoined(Exercise exercise, Member member) {
        Set<ParticipantKey> waitingParticipants = waitingPromotionService.findWaitingParticipants(exercise);
        if (waitingParticipants.contains(new ParticipantKey(false, member.getId()))) {
            return;
        }

        List<Long> recipientMemberIds = exercise.getParticipations().stream()
                .filter(participation -> participation.getExerciseMemberShipStatus() == ExerciseMemberShipStatus.PARTY_MEMBER)
                .map(participation -> participation.getMember().getId())
                .filter(memberId -> !memberId.equals(member.getId()))
                .filter(memberId -> !waitingParticipants.contains(new ParticipantKey(false, memberId)))
                .distinct()
                .toList();
        if (recipientMemberIds.isEmpty()) {
            return;
        }

        Party party = exercise.getParty();
        eventPublisher.publishEvent(ExerciseJoinedEvent.joined(
                exercise.getId(), party.getId(), party.getPartyName(),
                party.getPartyImg() != null ? party.getPartyImg().getImgKey() : null,
                exercise.getDate(), member.getDisplayName(), recipientMemberIds));
    }

    private record ParticipantRemoval(ExerciseCancelResult result, boolean rosterRemoved) {}
}
