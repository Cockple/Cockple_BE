package umc.cockple.demo.domain.exercise.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.events.ExerciseAttendanceChangedEvent;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.domain.exercise.service.support.calculator.ExerciseParticipantPositionCalculator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ExerciseWaitingPromotionService {

    private final ExerciseParticipantPositionCalculator positionCalculator;
    private final ApplicationEventPublisher eventPublisher;

    public Set<ParticipantKey> findWaitingParticipants(Exercise exercise) {
        if (!exercise.isOverCapacity()) {
            return Set.of();
        }
        return sortedParticipants(exercise).stream()
                .skip(exercise.getMaxCapacity())
                .map(Participant::key)
                .collect(Collectors.toUnmodifiableSet());
    }

    public Optional<PromotionCandidate> findPromotionCandidate(Exercise exercise, ParticipantKey cancelledParticipant) {
        if (!exercise.isOverCapacity()) {
            return Optional.empty();
        }

        List<Participant> participants = sortedParticipants(exercise);
        boolean cancellingConfirmedParticipant = participants.stream()
                .limit(exercise.getMaxCapacity())
                .anyMatch(participant -> participant.key().equals(cancelledParticipant));
        if (!cancellingConfirmedParticipant) {
            return Optional.empty();
        }

        return Optional.of(participants.get(exercise.getMaxCapacity()).toCandidate());
    }

    /**
     * 대기자 한 명을 확정으로 승격한다. 게임판 명단 추가와 승격 알림 발행까지만 담당한다.
     * 명단 변경 이벤트({@code GameBoardMembersChangedEvent})는 발행하지 않으며 호출 측이 발행한다.
     * 취소 경로는 취소 자체로 명단이 바뀌므로 승격 여부와 무관하게 항상 발행해야 한다.
     */
    public void promote(Exercise exercise, PromotionCandidate candidate) {
        admitToGameBoard(exercise, candidate.key());
        notifyPromoted(exercise, candidate);
    }

    /**
     * 정원 증가로 새로 확정된 대기자를 모두 승격하고, 승격된 대상 목록을 반환한다.
     * {@link #promote}와 마찬가지로 명단 변경 이벤트는 발행하지 않는다.
     * 호출 측은 반환 목록이 비어 있지 않을 때만 명단 변경 이벤트를 발행하면 된다.
     */
    public List<PromotionCandidate> promoteNewlyConfirmed(Exercise exercise, Set<ParticipantKey> previouslyWaiting) {
        List<PromotionCandidate> promoted = findNewlyConfirmed(exercise, previouslyWaiting).stream()
                .map(Participant::toCandidate)
                .toList();
        promoted.forEach(candidate -> promote(exercise, candidate));
        return promoted;
    }

    public record ParticipantKey(boolean guest, Long id) {}

    public record PromotionCandidate(ParticipantKey key, Long recipientMemberId, String guestName) {}

    private void admitToGameBoard(Exercise exercise, ParticipantKey key) {
        boolean found = key.guest()
                ? exercise.admitGuestToGameBoard(key.id())
                : exercise.admitMemberToGameBoard(key.id());
        if (!found) {
            // 취소 트랜잭션까지 롤백되지 않도록 예외 대신 경고만 남긴다.
            log.warn("승격 대상이 운동 참여자에 없어 게임판 명단에 추가하지 못했습니다 - exerciseId: {}, guest: {}, participantId: {}",
                    exercise.getId(), key.guest(), key.id());
        }
    }

    private List<Participant> findNewlyConfirmed(Exercise exercise, Set<ParticipantKey> previouslyWaiting) {
        if (previouslyWaiting.isEmpty()) {
            return List.of();
        }
        return sortedParticipants(exercise).stream()
                .limit(exercise.getMaxCapacity())
                .filter(participant -> previouslyWaiting.contains(participant.key()))
                .toList();
    }

    private void notifyPromoted(Exercise exercise, PromotionCandidate candidate) {
        Party party = exercise.getParty();
        eventPublisher.publishEvent(ExerciseAttendanceChangedEvent.changed(
                exercise.getId(), party.getId(), party.getPartyName(),
                party.getPartyImg() != null ? party.getPartyImg().getImgKey() : null,
                exercise.getDate(),
                candidate.key().guest() ? null : candidate.key().id(),
                List.of(candidate.recipientMemberId()), candidate.guestName()));
    }

    private List<Participant> sortedParticipants(Exercise exercise) {
        List<Participant> participants = new ArrayList<>();
        exercise.getParticipations().forEach(participation -> participants.add(new Participant(
                new ParticipantKey(false, participation.getMember().getId()),
                participation.getMember().getId(), null, participation.getCreatedAt())));
        exercise.getGuests().forEach(guest -> participants.add(new Participant(
                new ParticipantKey(true, guest.getId()),
                guest.getInviterId(), guest.getGuestName(), guest.getCreatedAt())));
        return positionCalculator.sortByJoinedAt(participants, Participant::joinedAt);
    }

    private record Participant(
            ParticipantKey key,
            Long recipientMemberId,
            String guestName,
            LocalDateTime joinedAt
    ) {
        PromotionCandidate toCandidate() {
            return new PromotionCandidate(key, recipientMemberId, guestName);
        }
    }
}
