package umc.cockple.demo.domain.exercise.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import umc.cockple.demo.domain.exercise.enums.ExerciseMemberShipStatus;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.support.fixture.ExerciseFixture;
import umc.cockple.demo.support.fixture.GuestFixture;
import umc.cockple.demo.support.fixture.MemberFixture;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Exercise 도메인")
class ExerciseTest {

    @Nested
    @DisplayName("addParticipation")
    class AddParticipation {

        @Test
        @DisplayName("모임 회원 참여를 완전한 연관관계로 생성한다")
        void partyMemberParticipation() {
            Exercise exercise = exercise();
            Member member = member();

            ExerciseParticipation participation = exercise.addParticipation(
                    member, ExerciseMemberShipStatus.PARTY_MEMBER);

            assertThat(participation.getExercise()).isSameAs(exercise);
            assertThat(participation.getMember()).isSameAs(member);
            assertThat(participation.getExerciseMemberShipStatus())
                    .isEqualTo(ExerciseMemberShipStatus.PARTY_MEMBER);
            assertThat(exercise.getParticipations()).containsExactly(participation);
            assertThat(exercise.getNowCapacity()).isEqualTo(1);
        }

        @Test
        @DisplayName("외부 회원 참여 유형을 구분한다")
        void externalMemberParticipation() {
            Exercise exercise = exercise();

            ExerciseParticipation participation = exercise.addParticipation(
                    member(), ExerciseMemberShipStatus.EXTERNAL_PARTICIPANT);

            assertThat(participation.getExerciseMemberShipStatus())
                    .isEqualTo(ExerciseMemberShipStatus.EXTERNAL_PARTICIPANT);
        }
    }

    @Nested
    @DisplayName("isAlreadyEnded")
    class IsAlreadyEnded {

        @Test
        @DisplayName("진행 중인 운동은 종료되지 않았다")
        void ongoingExerciseIsNotEnded() {
            Exercise exercise = ExerciseFixture.createOngoingExercise(null, true, false);

            assertThat(exercise.isAlreadyEnded()).isFalse();
        }

        @Test
        @DisplayName("오늘 이미 끝난 운동은 종료되었다")
        void exerciseEndedTodayIsEnded() {
            Exercise exercise = exerciseAt(todayInKorea(), LocalTime.MIN, LocalTime.MIN);

            assertThat(exercise.isAlreadyEnded()).isTrue();
        }

        @Test
        @DisplayName("종료 시간이 없으면 시작 시간을 종료 시간으로 본다")
        void nullEndTimeFallsBackToStartTime() {
            Exercise exercise = exerciseAt(todayInKorea(), LocalTime.MIN, null);

            assertThat(exercise.isAlreadyEnded()).isTrue();
        }

        @Test
        @DisplayName("아직 시작하지 않은 운동은 종료되지 않았다")
        void futureExerciseIsNotEnded() {
            Exercise exercise = exerciseAt(todayInKorea().plusDays(1), LocalTime.MIN, null);

            assertThat(exercise.isAlreadyEnded()).isFalse();
        }

        private LocalDate todayInKorea() {
            return LocalDate.now(ZoneId.of("Asia/Seoul"));
        }

        private Exercise exerciseAt(LocalDate date, LocalTime startTime, LocalTime endTime) {
            Exercise exercise = ExerciseFixture.createOngoingExercise(null, true, false);
            ReflectionTestUtils.setField(exercise, "date", date);
            ReflectionTestUtils.setField(exercise, "startTime", startTime);
            ReflectionTestUtils.setField(exercise, "endTime", endTime);
            return exercise;
        }
    }

    @Nested
    @DisplayName("게임판 명단 반영")
    class GameBoardRoster {

        @Test
        @DisplayName("정원 이내로 참여하면 게임판 명단에 추가된다")
        void confirmedParticipantJoinsRoster() {
            Exercise exercise = exerciseWithCapacity(2);

            exercise.addParticipation(member(), ExerciseMemberShipStatus.PARTY_MEMBER);

            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);
        }

        @Test
        @DisplayName("정원과 같은 인원까지는 명단에 추가되고 정원을 하나 넘는 가입부터 추가되지 않는다")
        void rosterAcceptsUpToCapacityOnly() {
            Exercise exercise = exerciseWithCapacity(2);
            exercise.addParticipation(memberWithId(10L), ExerciseMemberShipStatus.PARTY_MEMBER);
            exercise.addParticipation(memberWithId(11L), ExerciseMemberShipStatus.PARTY_MEMBER);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(2);

            exercise.addParticipation(memberWithId(12L), ExerciseMemberShipStatus.PARTY_MEMBER);

            assertThat(exercise.getParticipations()).hasSize(3);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(2);
        }

        @Test
        @DisplayName("정원을 초과해 참여한 대기 회원은 게임판 명단에 추가되지 않는다")
        void waitingMemberIsExcludedFromRoster() {
            Exercise exercise = exerciseWithCapacity(1);
            exercise.addParticipation(member(), ExerciseMemberShipStatus.PARTY_MEMBER);

            exercise.addParticipation(
                    MemberFixture.createMember("대기자", Gender.FEMALE, Level.B, 2002L),
                    ExerciseMemberShipStatus.PARTY_MEMBER);

            assertThat(exercise.getParticipations()).hasSize(2);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);
        }

        @Test
        @DisplayName("정원을 초과해 초대된 대기 게스트는 게임판 명단에 추가되지 않는다")
        void waitingGuestIsExcludedFromRoster() {
            Exercise exercise = exerciseWithCapacity(1);
            exercise.addParticipation(member(), ExerciseMemberShipStatus.PARTY_MEMBER);

            exercise.addGuest(GuestFixture.createGuest(null, 2001L));

            assertThat(exercise.getGuests()).hasSize(1);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);
        }

        @Test
        @DisplayName("승격된 대기 회원은 명단에 추가되고 다시 승격해도 중복 추가되지 않는다")
        void admitWaitingMemberIsIdempotent() {
            Exercise exercise = exerciseWithCapacity(1);
            exercise.addParticipation(memberWithId(10L), ExerciseMemberShipStatus.PARTY_MEMBER);
            Member waiting = MemberFixture.createMember("대기자", Gender.FEMALE, Level.B, 2002L);
            ReflectionTestUtils.setField(waiting, "id", 11L);
            exercise.addParticipation(waiting, ExerciseMemberShipStatus.PARTY_MEMBER);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);

            boolean first = exercise.admitMemberToGameBoard(11L);
            boolean second = exercise.admitMemberToGameBoard(11L);

            assertThat(first).isTrue();
            assertThat(second).isTrue();
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(2);
        }

        @Test
        @DisplayName("승격된 대기 게스트는 명단에 추가되고 다시 승격해도 중복 추가되지 않는다")
        void admitWaitingGuestIsIdempotent() {
            Exercise exercise = exerciseWithCapacity(1);
            exercise.addParticipation(member(), ExerciseMemberShipStatus.PARTY_MEMBER);
            Guest waiting = GuestFixture.createGuest(null, 2001L);
            ReflectionTestUtils.setField(waiting, "id", 21L);
            exercise.addGuest(waiting);
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);

            boolean first = exercise.admitGuestToGameBoard(21L);
            boolean second = exercise.admitGuestToGameBoard(21L);

            assertThat(first).isTrue();
            assertThat(second).isTrue();
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(2);
        }

        @Test
        @DisplayName("참여자에 없는 대상을 승격하려 하면 false를 반환하고 명단은 변하지 않는다")
        void admitUnknownParticipantDoesNothing() {
            Exercise exercise = exerciseWithCapacity(1);
            exercise.addParticipation(memberWithId(10L), ExerciseMemberShipStatus.PARTY_MEMBER);

            boolean memberAdmitted = exercise.admitMemberToGameBoard(999L);
            boolean guestAdmitted = exercise.admitGuestToGameBoard(999L);

            assertThat(memberAdmitted).isFalse();
            assertThat(guestAdmitted).isFalse();
            assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);
        }
    }

    @Test
    @DisplayName("참여를 제거하면 현재 인원이 감소한다")
    void removeParticipation() {
        Exercise exercise = exercise();
        ExerciseParticipation participation = exercise.addParticipation(
                member(), ExerciseMemberShipStatus.PARTY_MEMBER);

        boolean removed = exercise.removeParticipation(participation);

        assertThat(removed).isTrue();
        assertThat(exercise.getParticipations()).doesNotContain(participation);
        assertThat(exercise.getNowCapacity()).isZero();
    }

    @Test
    @DisplayName("명단에 없는 대기자를 제거하면 false를 반환한다")
    void removingWaitingParticipantReturnsFalse() {
        Exercise exercise = exerciseWithCapacity(1);
        exercise.addParticipation(memberWithId(10L), ExerciseMemberShipStatus.PARTY_MEMBER);
        ExerciseParticipation waiting = exercise.addParticipation(
                memberWithId(11L), ExerciseMemberShipStatus.PARTY_MEMBER);

        boolean removed = exercise.removeParticipation(waiting);

        assertThat(removed).isFalse();
        assertThat(exercise.getGameBoard().getGameBoardMembers()).hasSize(1);
    }

    private Exercise exercise() {
        return ExerciseFixture.createExercise(null, LocalDate.of(2099, 12, 31));
    }

    private Exercise exerciseWithCapacity(int maxCapacity) {
        return ExerciseFixture.createExerciseWithAddr(null, LocalDate.of(2099, 12, 31), maxCapacity);
    }

    private Member memberWithId(Long id) {
        Member member = member();
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }

    private Member member() {
        return MemberFixture.createMember("참여자", Gender.MALE, Level.B, 2001L);
    }
}
