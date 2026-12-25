package umc.cockple.demo.domain.exercise.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.exception.ExerciseErrorCode;
import umc.cockple.demo.domain.exercise.exception.ExerciseException;
import umc.cockple.demo.domain.exercise.repository.ExerciseParticipationRepository;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.member.service.query.lookup.MemberPartyLookupService;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.support.fixture.ExerciseFixture;
import umc.cockple.demo.support.fixture.MemberFixture;
import umc.cockple.demo.support.fixture.PartyFixture;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
@DisplayName("ExerciseValidator - 진행 중인 운동")
class ExerciseValidatorTest {

    @Mock private MemberPartyLookupService memberPartyLookupService;
    @Mock private ExerciseParticipationRepository exerciseParticipationRepository;

    @InjectMocks private ExerciseValidator exerciseValidator;

    private Member manager;
    private Party party;
    private Exercise ongoingExercise;

    @BeforeEach
    void setUp() {
        manager = MemberFixture.createMember("모임장", Gender.MALE, Level.A, 1001L, LocalDate.of(2000, 1, 1));
        ReflectionTestUtils.setField(manager, "id", 1L);
        party = PartyFixture.createParty("테스트 모임", manager.getId(),
                PartyFixture.createPartyAddr("서울특별시", "강남구"));
        ongoingExercise = ExerciseFixture.createOngoingExercise(party, true, false);
    }

    @Test
    @DisplayName("운동 신청을 허용한다")
    void allowsJoin() {
        given(memberPartyLookupService.isPartyMember(party, manager)).willReturn(true);

        assertThatCode(() -> exerciseValidator.validateJoinExercise(ongoingExercise, manager))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("게스트 초대를 허용한다")
    void allowsGuestInvitation() {
        given(memberPartyLookupService.isPartyMember(party, manager)).willReturn(true);

        assertThatCode(() -> exerciseValidator.validateGuestInvitation(ongoingExercise, manager))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("본인 참여 취소는 거부한다")
    void rejectsCancelParticipation() {
        assertErrorCode(() -> exerciseValidator.validateCancelParticipation(ongoingExercise),
                ExerciseErrorCode.EXERCISE_ALREADY_STARTED_CANCEL);
    }

    @Test
    @DisplayName("게스트 초대 취소는 거부한다")
    void rejectsCancelGuestInvitation() {
        assertErrorCode(() -> exerciseValidator.validateCancelGuestInvitation(ongoingExercise, null, manager),
                ExerciseErrorCode.EXERCISE_ALREADY_STARTED_CANCEL);
    }

    @Test
    @DisplayName("매니저의 참여 취소는 거부한다")
    void rejectsCancelByManager() {
        assertErrorCode(() -> exerciseValidator.validateCancelCommonParticipationByManager(ongoingExercise, manager),
                ExerciseErrorCode.EXERCISE_ALREADY_STARTED_CANCEL);
    }

    @Test
    @DisplayName("운동 수정은 거부한다")
    void rejectsUpdate() {
        assertErrorCode(() -> exerciseValidator.validateUpdateExercise(ongoingExercise, manager, null),
                ExerciseErrorCode.EXERCISE_ALREADY_STARTED_UPDATE);
    }

    private void assertErrorCode(Runnable validation, ExerciseErrorCode errorCode) {
        assertThatThrownBy(validation::run)
                .isInstanceOfSatisfying(ExerciseException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo(errorCode));
    }
}
