package umc.cockple.demo.domain.exercise.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.events.ExerciseAttendanceChangedEvent;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.domain.exercise.service.support.calculator.ExerciseParticipantPositionCalculator;
import umc.cockple.demo.domain.exercise.service.support.publisher.GameBoardRosterEventPublisher;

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
    private final GameBoardRosterEventPublisher rosterEventPublisher;

    public Set<ParticipantKey> findWaitingParticipants(Exercise exercise) {
        if (!exercise.isOverCapacity()) {
            return Set.of();
        }
        return sortedParticipants(exercise).stream()
                .skip(exercise.getMaxCapacity())
                .map(Participant::key)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 참여자를 취소하기 전에 호출해, 취소자가 확정 인원이었는지와 승격 대상을 한 번의 정렬로 함께 판단한다.
     * 정원을 넘지 않았다면 대기자가 없으므로, 취소자는 확정 인원이고 승격 대상은 없다.
     */
    public CancellationOutcome assessCancellation(Exercise exercise, ParticipantKey cancelledParticipant) {
        if (!exercise.isOverCapacity()) {
            return CancellationOutcome.confirmedWithoutPromotion();
        }

        List<Participant> participants = sortedParticipants(exercise);
        boolean cancellingConfirmedParticipant = participants.stream()
                .limit(exercise.getMaxCapacity())
                .anyMatch(participant -> participant.key().equals(cancelledParticipant));
        if (!cancellingConfirmedParticipant) {
            return CancellationOutcome.waiting();
        }

        return CancellationOutcome.confirmedWithPromotion(participants.get(exercise.getMaxCapacity()).toCandidate());
    }

    /**
     * 참여 취소 뒤의 후속 처리를 한다. 승격 대상이 있으면 게임판 명단에 추가하고 승격 알림을 발행한다.
     * 명단 변경 이벤트는 취소자가 명단에서 실제로 삭제되었거나 승격 대상이 있을 때 발행한다.
     * 가입 순번상 대기자여도 명단에 남아 있을 수 있으므로, 순번으로 명단 변경 여부를 판단하지 않는다.
     */
    public void settleCancellation(
            Exercise exercise, CancellationOutcome outcome, boolean rosterRemoved, Long actorMemberId) {
        outcome.promotionCandidate().ifPresent(promotionCandidate -> promote(exercise, promotionCandidate));
        if (rosterRemoved || outcome.promotionCandidate().isPresent()) {
            rosterEventPublisher.publishMembersChanged(exercise, actorMemberId);
        }
    }

    /**
     * 정원 증가로 새로 확정된 대기자를 모두 승격한다.
     * 정원 증가만으로는 명단이 바뀌지 않으므로, 승격된 대기자가 있을 때만 명단 변경 이벤트를 발행한다.
     */
    public void promoteNewlyConfirmed(Exercise exercise, Set<ParticipantKey> previouslyWaiting, Long actorMemberId) {
        List<PromotionCandidate> promoted = findNewlyConfirmed(exercise, previouslyWaiting).stream()
                .map(Participant::toCandidate)
                .toList();
        promoted.forEach(candidate -> promote(exercise, candidate));
        if (!promoted.isEmpty()) {
            rosterEventPublisher.publishMembersChanged(exercise, actorMemberId);
        }
    }

    public record ParticipantKey(boolean guest, Long id) {}

    /**
     * 취소 전에 평가한 취소자의 위치와 승격 대상이다. 대기자가 취소하면 승격 대상이 항상 비어 있도록 정적 팩터리로만 만든다.
     */
    public record CancellationOutcome(boolean cancellingConfirmedParticipant, Optional<PromotionCandidate> promotionCandidate) {

        static CancellationOutcome waiting() {
            return new CancellationOutcome(false, Optional.empty());
        }

        static CancellationOutcome confirmedWithoutPromotion() {
            return new CancellationOutcome(true, Optional.empty());
        }

        static CancellationOutcome confirmedWithPromotion(PromotionCandidate candidate) {
            return new CancellationOutcome(true, Optional.of(candidate));
        }
    }

    public record PromotionCandidate(ParticipantKey key, Long recipientMemberId, String guestName) {}

    private void promote(Exercise exercise, PromotionCandidate candidate) {
        if (!admitToGameBoard(exercise, candidate.key())) {
            return;
        }
        notifyPromoted(exercise, candidate);
    }

    private boolean admitToGameBoard(Exercise exercise, ParticipantKey key) {
        boolean found = key.guest()
                ? exercise.admitGuestToGameBoard(key.id())
                : exercise.admitMemberToGameBoard(key.id());
        if (!found) {
            // 취소 트랜잭션까지 롤백되지 않도록 예외 대신 경고만 남기고, 명단에 없는 대상에게는 승격 알림도 보내지 않는다.
            log.warn("승격 대상이 운동 참여자에 없어 명단 추가와 승격 알림을 건너뜁니다 - exerciseId: {}, guest: {}, participantId: {}",
                    exercise.getId(), key.guest(), key.id());
        }
        return found;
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
