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
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCancelByManagerCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseGuestInviteCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateCommand;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseGuestInviteResult;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("운동 대기자-게임판 명단 동기화")
class ExerciseWaitingRosterIntegrationTest extends IntegrationTestBase {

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

    private Member manager;
    private Member first;
    private Member second;
    private Exercise exercise;

    @BeforeEach
    void setUp() {
        manager = memberRepository.save(MemberFixture.createMember(
                "모임장", Gender.MALE, Level.A, 93001L, LocalDate.of(1995, 1, 1)));
        first = memberRepository.save(MemberFixture.createMember(
                "첫 번째 회원", Gender.FEMALE, Level.B, 93002L, LocalDate.of(2000, 1, 1)));
        second = memberRepository.save(MemberFixture.createMember(
                "두 번째 회원", Gender.FEMALE, Level.B, 93003L, LocalDate.of(2000, 1, 1)));

        PartyAddr address = partyAddrRepository.save(
                PartyFixture.createPartyAddr("서울특별시", "대기명단구"));
        Party party = partyRepository.save(
                PartyFixture.createParty("대기 명단 모임", manager.getId(), address));

        memberPartyRepository.save(MemberFixture.createMemberParty(party, manager, Role.PARTY_MANAGER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, first, Role.PARTY_MEMBER));
        memberPartyRepository.save(MemberFixture.createMemberParty(party, second, Role.PARTY_MEMBER));

        party.addLevel(Gender.FEMALE, Level.B);
        partyRepository.save(party);

        exercise = exerciseRepository.save(
                ExerciseFixture.createExerciseWithAddr(party, LocalDate.of(2035, 6, 30), 1));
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
    @DisplayName("정원을 초과해 가입한 회원과 게스트는 명단에 추가되지 않는다")
    void overCapacityJoin_isExcludedFromRoster() {
        join(first);
        join(second);
        inviteGuest();

        assertThat(rosterMemberIds()).containsExactly(first.getId());
        assertThat(rosterGuestIds()).isEmpty();
    }

    @Test
    @DisplayName("확정 회원이 본인 취소하면 첫 대기자만 명단에 추가된다")
    void confirmedMemberSelfCancel_promotesFirstWaitingOnly() {
        join(first);
        join(second);
        ExerciseGuestInviteResult guest = inviteGuest();

        participationCommandService.cancelParticipation(exercise.getId(), first.getId());

        assertThat(rosterMemberIds()).containsExactly(second.getId());
        assertThat(rosterGuestIds()).doesNotContain(guest.guestId());
    }

    @Test
    @DisplayName("매니저가 확정 회원을 취소하면 첫 대기자가 명단에 추가된다")
    void managerCancelConfirmedMember_promotesFirstWaiting() {
        join(first);
        join(second);

        participationCommandService.cancelParticipationByManager(
                exercise.getId(), first.getId(), manager.getId(),
                new ExerciseCancelByManagerCommand(false));

        assertThat(rosterMemberIds()).containsExactly(second.getId());
    }

    @Test
    @DisplayName("확정 게스트의 초대를 취소하면 첫 대기 회원이 명단에 추가된다")
    void confirmedGuestInvitationCancel_promotesFirstWaiting() {
        ExerciseGuestInviteResult guest = inviteGuest();
        join(first);
        assertThat(rosterGuestIds()).containsExactly(guest.guestId());
        assertThat(rosterMemberIds()).isEmpty();

        guestCommandService.cancelGuestInvitation(exercise.getId(), guest.guestId(), manager.getId());

        assertThat(rosterGuestIds()).isEmpty();
        assertThat(rosterMemberIds()).containsExactly(first.getId());
    }

    @Test
    @DisplayName("매니저가 확정 게스트를 취소하면 첫 대기 회원이 명단에 추가된다")
    void managerCancelConfirmedGuest_promotesFirstWaiting() {
        ExerciseGuestInviteResult guest = inviteGuest();
        join(first);

        participationCommandService.cancelParticipationByManager(
                exercise.getId(), guest.guestId(), manager.getId(),
                new ExerciseCancelByManagerCommand(true));

        assertThat(rosterGuestIds()).isEmpty();
        assertThat(rosterMemberIds()).containsExactly(first.getId());
    }

    @Test
    @DisplayName("정원을 늘리면 새로 확정된 대기자 회원과 게스트가 모두 명단에 추가된다")
    void capacityIncrease_promotesAllNewlyConfirmed() {
        join(first);
        join(second);
        ExerciseGuestInviteResult guest = inviteGuest();

        lifecycleCommandService.updateExercise(
                exercise.getId(), manager.getId(),
                ExerciseUpdateCommand.builder().maxCapacity(3).build(), null);

        assertThat(rosterMemberIds()).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(rosterGuestIds()).containsExactly(guest.guestId());
    }

    @Test
    @DisplayName("정원을 일부만 늘리면 가입 순서상 확정되는 대기자만 명단에 추가된다")
    void partialCapacityIncrease_promotesOnlyConfirmed() {
        join(first);
        join(second);
        inviteGuest();

        lifecycleCommandService.updateExercise(
                exercise.getId(), manager.getId(),
                ExerciseUpdateCommand.builder().maxCapacity(2).build(), null);

        assertThat(rosterMemberIds()).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(rosterGuestIds()).isEmpty();
    }

    @Test
    @DisplayName("대기 회원이 본인 취소해도 오류 없이 처리되고 명단은 그대로다")
    void waitingMemberSelfCancel_keepsRoster() {
        join(first);
        join(second);

        participationCommandService.cancelParticipation(exercise.getId(), second.getId());

        assertThat(rosterMemberIds()).containsExactly(first.getId());
        assertThat(exerciseParticipationRepository.existsByExerciseAndMember(exercise, second)).isFalse();
    }

    @Test
    @DisplayName("대기 게스트의 초대를 취소해도 오류 없이 처리되고 명단은 그대로다")
    void waitingGuestInvitationCancel_keepsRoster() {
        join(first);
        ExerciseGuestInviteResult guest = inviteGuest();

        guestCommandService.cancelGuestInvitation(exercise.getId(), guest.guestId(), manager.getId());

        assertThat(rosterMemberIds()).containsExactly(first.getId());
        assertThat(guestRepository.existsById(guest.guestId())).isFalse();
    }

    @Test
    @DisplayName("대기자가 없는 상태에서 정원을 늘려도 명단은 그대로다")
    void capacityIncreaseWithoutWaiting_keepsRoster() {
        join(first);

        lifecycleCommandService.updateExercise(
                exercise.getId(), manager.getId(),
                ExerciseUpdateCommand.builder().maxCapacity(3).build(), null);

        assertThat(rosterMemberIds()).containsExactly(first.getId());
        assertThat(rosterGuestIds()).isEmpty();
    }

    private void join(Member member) {
        participationCommandService.joinExercise(exercise.getId(), member.getId());
    }

    private ExerciseGuestInviteResult inviteGuest() {
        return guestCommandService.inviteGuest(
                exercise.getId(),
                ExerciseGuestInviteCommand.builder()
                        .guestName("초대 게스트")
                        .gender(Gender.MALE)
                        .level(Level.C)
                        .inviterId(manager.getId())
                        .build());
    }

    private List<Long> rosterMemberIds() {
        return jdbcTemplate.queryForList(
                "SELECT member_id FROM game_board_member WHERE game_board_id = ? AND member_id IS NOT NULL",
                Long.class,
                exercise.getGameBoard().getId());
    }

    private List<Long> rosterGuestIds() {
        return jdbcTemplate.queryForList(
                "SELECT guest_id FROM game_board_member WHERE game_board_id = ? AND guest_id IS NOT NULL",
                Long.class,
                exercise.getGameBoard().getId());
    }
}
