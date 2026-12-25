package umc.cockple.demo.domain.exercise.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.domain.ExerciseParticipation;
import umc.cockple.demo.domain.exercise.domain.Guest;
import umc.cockple.demo.domain.exercise.enums.ExerciseMemberShipStatus;
import umc.cockple.demo.domain.exercise.events.ExerciseAttendanceChangedEvent;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService.ParticipantKey;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService.CancellationOutcome;
import umc.cockple.demo.domain.exercise.service.ExerciseWaitingPromotionService.PromotionCandidate;
import umc.cockple.demo.domain.exercise.service.support.calculator.ExerciseParticipantPositionCalculator;
import umc.cockple.demo.domain.exercise.service.support.publisher.GameBoardRosterEventPublisher;
import umc.cockple.demo.domain.game.domain.GameBoardMember;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.support.fixture.ExerciseFixture;
import umc.cockple.demo.support.fixture.GuestFixture;
import umc.cockple.demo.support.fixture.MemberFixture;
import umc.cockple.demo.support.fixture.PartyFixture;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ExerciseWaitingPromotionServiceTest {

    private static final Long ACTOR_MEMBER_ID = 1L;

    @Spy private ExerciseParticipantPositionCalculator positionCalculator = new ExerciseParticipantPositionCalculator();
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private GameBoardRosterEventPublisher rosterEventPublisher;
    @InjectMocks private ExerciseWaitingPromotionService service;

    private Exercise exercise;
    private ExerciseParticipation confirmed;
    private Guest firstWaiting;

    @BeforeEach
    void setUp() {
        Member member = MemberFixture.createMember("참여자", Gender.MALE, Level.B, 1001L);
        ReflectionTestUtils.setField(member, "id", 1L);
        Party party = PartyFixture.createParty("모임", member.getId(), PartyFixture.createPartyAddr("서울", "강남"));
        ReflectionTestUtils.setField(party, "id", 10L);
        exercise = ExerciseFixture.createExerciseWithAddr(party, LocalDate.of(2099, 12, 31), 1);
        ReflectionTestUtils.setField(exercise, "id", 100L);
        confirmed = exercise.addParticipation(member, ExerciseMemberShipStatus.PARTY_MEMBER);
        ReflectionTestUtils.setField(confirmed, "createdAt", LocalDate.of(2099, 1, 1).atStartOfDay());

        firstWaiting = GuestFixture.createGuest(exercise, 99L, "첫 대기 게스트", Gender.FEMALE);
        ReflectionTestUtils.setField(firstWaiting, "id", 2L);
        ReflectionTestUtils.setField(firstWaiting, "createdAt", LocalDate.of(2099, 1, 2).atStartOfDay());
        Member laterMember = MemberFixture.createMember("다음 대기자", Gender.MALE, Level.B, 1002L);
        ReflectionTestUtils.setField(laterMember, "id", 2L);
        ExerciseParticipation laterWaiting = exercise.addParticipation(laterMember, ExerciseMemberShipStatus.PARTY_MEMBER);
        ReflectionTestUtils.setField(laterWaiting, "createdAt", LocalDate.of(2099, 1, 3).atStartOfDay());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("취소 전 한 번만 정렬하고 확정 인원이 빠진 경우에만 첫 대기자에게 알리며, 대기자 취소는 명단 변경 이벤트도 발행하지 않는다")
    void cancellationSortsOnlyOnce(boolean cancelWaitingGuest) {
        ParticipantKey cancelled = cancelWaitingGuest
                ? new ParticipantKey(true, firstWaiting.getId())
                : new ParticipantKey(false, confirmed.getMember().getId());
        CancellationOutcome outcome = service.assessCancellation(exercise, cancelled);

        boolean rosterRemoved = cancelWaitingGuest
                ? exercise.removeGuest(firstWaiting)
                : exercise.removeParticipation(confirmed);
        service.settleCancellation(exercise, outcome, rosterRemoved, ACTOR_MEMBER_ID);

        verify(positionCalculator, times(1)).sortByJoinedAt(anyList(), any());
        if (cancelWaitingGuest) {
            assertThat(outcome.cancellingConfirmedParticipant()).isFalse();
            assertThat(outcome.promotionCandidate()).isEmpty();
            verifyNoInteractions(eventPublisher, rosterEventPublisher);
        } else {
            assertThat(outcome.cancellingConfirmedParticipant()).isTrue();
            verify(rosterEventPublisher).publishMembersChanged(exercise, ACTOR_MEMBER_ID);
            ArgumentCaptor<ExerciseAttendanceChangedEvent> captor = ArgumentCaptor.forClass(ExerciseAttendanceChangedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().recipientMemberIds()).containsExactly(99L);
            assertThat(captor.getValue().guestName()).isEqualTo("첫 대기 게스트");
        }
    }

    @Test
    @DisplayName("정원 증가로 새로 확정된 대기자는 명단에 추가하고 알림과 명단 변경 이벤트를 발행한다")
    void promoteNewlyConfirmedAdmitsAndPublishes() {
        Set<ParticipantKey> previouslyWaiting = service.findWaitingParticipants(exercise);
        ReflectionTestUtils.setField(exercise, "maxCapacity", 2);
        int rosterBefore = exercise.getGameBoard().getGameBoardMembers().size();

        service.promoteNewlyConfirmed(exercise, previouslyWaiting, ACTOR_MEMBER_ID);

        assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(rosterBefore + 1);
        ArgumentCaptor<ExerciseAttendanceChangedEvent> captor = ArgumentCaptor.forClass(ExerciseAttendanceChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().recipientMemberIds()).containsExactly(99L);
        verify(rosterEventPublisher).publishMembersChanged(exercise, ACTOR_MEMBER_ID);
    }

    @Test
    @DisplayName("새로 확정된 대기자가 없으면 알림과 명단 변경 이벤트를 모두 발행하지 않는다")
    void promoteNewlyConfirmedWithoutPromotionPublishesNothing() {
        service.promoteNewlyConfirmed(exercise, Set.of(), ACTOR_MEMBER_ID);

        verifyNoInteractions(eventPublisher, rosterEventPublisher);
    }

    @Test
    @DisplayName("승격 대상이 참여자에 없으면 예외 없이 승격 알림은 건너뛰고 명단 변경 이벤트만 발행한다")
    void settleCancellationSkipsNotificationForUnknownCandidate() {
        PromotionCandidate unknown = new PromotionCandidate(new ParticipantKey(false, 999L), 999L, null);
        int rosterBefore = exercise.getGameBoard().getGameBoardMembers().size();

        assertThatCode(() -> service.settleCancellation(exercise, CancellationOutcome.confirmedWithPromotion(unknown), true, ACTOR_MEMBER_ID))
                .doesNotThrowAnyException();

        assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(rosterBefore);
        verifyNoInteractions(eventPublisher);
        verify(rosterEventPublisher).publishMembersChanged(exercise, ACTOR_MEMBER_ID);
    }

    @Test
    @DisplayName("대기 회원이 취소하면 승격 알림과 명단 변경 이벤트를 모두 발행하지 않는다")
    void cancellingWaitingMemberPublishesNothing() {
        ParticipantKey waitingMember = new ParticipantKey(false, 2L);
        CancellationOutcome outcome = service.assessCancellation(exercise, waitingMember);
        int rosterBefore = exercise.getGameBoard().getGameBoardMembers().size();

        service.settleCancellation(exercise, outcome, false, ACTOR_MEMBER_ID);

        assertThat(outcome.cancellingConfirmedParticipant()).isFalse();
        assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(rosterBefore);
        verifyNoInteractions(eventPublisher, rosterEventPublisher);
    }

    @Test
    @DisplayName("대기자가 없을 때 확정 인원이 취소하면 승격 알림 없이 명단 변경 이벤트만 발행한다")
    void cancellingConfirmedWithoutWaitingPublishesRosterEventOnly() {
        ReflectionTestUtils.setField(exercise, "maxCapacity", 3);
        ParticipantKey confirmedMember = new ParticipantKey(false, confirmed.getMember().getId());

        CancellationOutcome outcome = service.assessCancellation(exercise, confirmedMember);
        boolean rosterRemoved = exercise.removeParticipation(confirmed);
        service.settleCancellation(exercise, outcome, rosterRemoved, ACTOR_MEMBER_ID);

        assertThat(outcome.cancellingConfirmedParticipant()).isTrue();
        assertThat(outcome.promotionCandidate()).isEmpty();
        verifyNoInteractions(eventPublisher);
        verify(rosterEventPublisher).publishMembersChanged(exercise, ACTOR_MEMBER_ID);
    }

    @Test
    @DisplayName("명단에 남아 있는 대기자가 취소하면 승격 없이 명단 변경 이벤트를 발행한다")
    void cancellingWaitingParticipantOnRosterPublishesRosterEvent() {
        exercise.getGameBoard().addGameBoardMember(GameBoardMember.createFromGuest(firstWaiting));
        CancellationOutcome outcome = service.assessCancellation(
                exercise, new ParticipantKey(true, firstWaiting.getId()));

        boolean rosterRemoved = exercise.removeGuest(firstWaiting);
        service.settleCancellation(exercise, outcome, rosterRemoved, ACTOR_MEMBER_ID);

        assertThat(rosterRemoved).isTrue();
        verifyNoInteractions(eventPublisher);
        verify(rosterEventPublisher).publishMembersChanged(exercise, ACTOR_MEMBER_ID);
    }
}
