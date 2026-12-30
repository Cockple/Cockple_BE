package umc.cockple.demo.domain.exercise.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.repository.ExerciseParticipationRepository;
import umc.cockple.demo.domain.exercise.repository.ExerciseRepository;
import umc.cockple.demo.domain.exercise.repository.GuestRepository;
import umc.cockple.demo.domain.exercise.service.command.ExerciseGuestCommandService;
import umc.cockple.demo.domain.exercise.service.command.ExerciseLifecycleCommandService;
import umc.cockple.demo.domain.exercise.service.command.ExerciseParticipationCommandService;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseGuestInviteCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateCommand;
import umc.cockple.demo.domain.game.repository.GameRepository;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.member.repository.MemberPartyRepository;
import umc.cockple.demo.domain.member.repository.MemberRepository;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.domain.party.domain.PartyAddr;
import umc.cockple.demo.domain.party.repository.PartyAddrRepository;
import umc.cockple.demo.domain.party.repository.PartyRepository;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.global.enums.Role;
import umc.cockple.demo.support.IntegrationTestBase;
import umc.cockple.demo.support.fixture.ExerciseFixture;
import umc.cockple.demo.support.fixture.MemberFixture;
import umc.cockple.demo.support.fixture.PartyFixture;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("운동 정원 경쟁 동시성")
class ExerciseCapacityConcurrencyIntegrationTest extends IntegrationTestBase {

    // 경쟁은 확률적으로 재현되므로 매 라운드 새 운동을 만들어 여러 번 반복한다.
    private static final int ROUNDS = 10;

    @Autowired ExerciseParticipationCommandService participationCommandService;
    @Autowired ExerciseGuestCommandService guestCommandService;
    @Autowired ExerciseLifecycleCommandService lifecycleCommandService;
    @Autowired MemberRepository memberRepository;
    @Autowired MemberPartyRepository memberPartyRepository;
    @Autowired PartyAddrRepository partyAddrRepository;
    @Autowired PartyRepository partyRepository;
    @Autowired ExerciseRepository exerciseRepository;
    @Autowired ExerciseParticipationRepository exerciseParticipationRepository;
    @Autowired GuestRepository guestRepository;
    @Autowired GameRepository gameRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    private Party party;
    private Member manager;
    private Member first;
    private Member second;
    private Member third;
    private Member fourth;

    @BeforeEach
    void setUp() {
        manager = memberRepository.save(MemberFixture.createMember(
                "모임장", Gender.MALE, Level.A, 96001L, LocalDate.of(1995, 1, 1)));
        first = memberRepository.save(MemberFixture.createMember(
                "첫 번째 회원", Gender.FEMALE, Level.B, 96002L, LocalDate.of(2000, 1, 1)));
        second = memberRepository.save(MemberFixture.createMember(
                "두 번째 회원", Gender.FEMALE, Level.B, 96003L, LocalDate.of(2000, 1, 1)));
        third = memberRepository.save(MemberFixture.createMember(
                "세 번째 회원", Gender.FEMALE, Level.B, 96004L, LocalDate.of(2000, 1, 1)));
        fourth = memberRepository.save(MemberFixture.createMember(
                "네 번째 회원", Gender.FEMALE, Level.B, 96005L, LocalDate.of(2000, 1, 1)));

        PartyAddr address = partyAddrRepository.save(
                PartyFixture.createPartyAddr("서울특별시", "정원경쟁구"));
        party = partyRepository.save(
                PartyFixture.createParty("정원 경쟁 모임", manager.getId(), address));

        memberPartyRepository.save(MemberFixture.createMemberParty(party, manager, Role.PARTY_MANAGER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, first, Role.PARTY_MEMBER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, second, Role.PARTY_MEMBER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, third, Role.PARTY_MEMBER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, fourth, Role.PARTY_MEMBER));

        party.addLevel(Gender.FEMALE, Level.B);
        partyRepository.save(party);
    }

    @AfterEach
    void tearDown() {
        gameRepository.deleteAll();
        jdbcTemplate.update("DELETE FROM game_board_member");
        guestRepository.deleteAll();
        exerciseParticipationRepository.deleteAll();
        exerciseRepository.deleteAll();
        memberPartyRepository.deleteAll();
        partyRepository.deleteAll();
        partyAddrRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("마지막 한 자리에 서로 다른 회원 둘이 동시에 가입해도 명단에는 정원만큼만 들어간다")
    void lastSeatContention_joinByTwoMembers_rosterStaysWithinCapacity() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Exercise exercise = createExercise(1);

            runConcurrently(
                    () -> join(exercise, first),
                    () -> join(exercise, second));

            assertThat(participantCount(exercise)).isEqualTo(2);
            assertThat(rosterCount(exercise)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("마지막 한 자리에 회원 가입과 게스트 초대가 동시에 들어와도 명단에는 정원만큼만 들어간다")
    void lastSeatContention_joinAndGuestInvite_rosterStaysWithinCapacity() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Exercise exercise = createExercise(1);

            runConcurrently(
                    () -> join(exercise, first),
                    () -> inviteGuest(exercise));

            assertThat(participantCount(exercise)).isEqualTo(2);
            assertThat(rosterCount(exercise)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("서로 다른 운동에 동시에 가입하면 서로를 기다리지 않고 각자 명단에 들어간다")
    void joinsToDifferentExercises_doNotBlockEachOther() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Exercise firstExercise = createExercise(1);
            Exercise secondExercise = createExercise(1);

            runConcurrently(
                    () -> join(firstExercise, first),
                    () -> join(secondExercise, second));

            assertThat(rosterCount(firstExercise)).isEqualTo(1);
            assertThat(rosterCount(secondExercise)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("확정 회원 둘이 동시에 취소해도 대기자 둘이 모두 명단에 추가된다")
    void concurrentCancelOfTwoConfirmed_promotesBothWaiting() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Exercise exercise = createExercise(2);
            join(exercise, first);
            join(exercise, second);
            join(exercise, third);
            join(exercise, fourth);

            runConcurrently(
                    () -> cancel(exercise, first),
                    () -> cancel(exercise, second));

            assertThat(rosterMemberIds(exercise)).containsExactlyInAnyOrder(third.getId(), fourth.getId());
        }
    }

    @Test
    @DisplayName("정원 증가와 신규 가입이 동시에 일어나도 빈 자리가 있으면 가입자가 명단에 들어간다")
    void capacityIncreaseAndJoin_fillsEveryAvailableSeat() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Exercise exercise = createExercise(1);
            join(exercise, first);

            runConcurrently(
                    () -> increaseCapacity(exercise, 2),
                    () -> join(exercise, second));

            assertThat(participantCount(exercise)).isEqualTo(2);
            assertThat(rosterCount(exercise)).isEqualTo(2);
        }
    }

    private Exercise createExercise(int maxCapacity) {
        return exerciseRepository.save(
                ExerciseFixture.createExerciseWithAddr(party, LocalDate.of(2035, 6, 30), maxCapacity));
    }

    private Void join(Exercise exercise, Member member) {
        participationCommandService.joinExercise(exercise.getId(), member.getId());
        return null;
    }

    private Void cancel(Exercise exercise, Member member) {
        participationCommandService.cancelParticipation(exercise.getId(), member.getId());
        return null;
    }

    private Void increaseCapacity(Exercise exercise, int maxCapacity) {
        lifecycleCommandService.updateExercise(
                exercise.getId(), manager.getId(),
                ExerciseUpdateCommand.builder().maxCapacity(maxCapacity).build(), null);
        return null;
    }

    private Void inviteGuest(Exercise exercise) {
        guestCommandService.inviteGuest(
                exercise.getId(),
                ExerciseGuestInviteCommand.builder()
                        .guestName("초대 게스트")
                        .gender(Gender.MALE)
                        .level(Level.C)
                        .inviterId(manager.getId())
                        .build());
        return null;
    }

    /**
     * 모든 작업을 같은 순간에 시작시키고, 하나라도 예외로 끝나면 그 예외로 테스트를 실패시킨다.
     */
    @SafeVarargs
    private void runConcurrently(Callable<Void>... tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch ready = new CountDownLatch(tasks.length);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<Void> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private int participantCount(Exercise exercise) {
        return count("SELECT COUNT(*) FROM member_exercise WHERE exercise_id = ?", exercise.getId())
                + count("SELECT COUNT(*) FROM guest WHERE exercise_id = ?", exercise.getId());
    }

    private List<Long> rosterMemberIds(Exercise exercise) {
        return jdbcTemplate.queryForList(
                "SELECT member_id FROM game_board_member WHERE game_board_id = ? AND member_id IS NOT NULL",
                Long.class,
                exercise.getGameBoard().getId());
    }

    private int rosterCount(Exercise exercise) {
        return count("SELECT COUNT(*) FROM game_board_member WHERE game_board_id = ?",
                exercise.getGameBoard().getId());
    }

    private int count(String sql, Long id) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, id);
        return count == null ? 0 : count;
    }
}
