package umc.cockple.demo.domain.exercise.service;

import org.junit.jupiter.api.AfterEach;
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
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCreateCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateCommand;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.member.service.query.lookup.MemberPartyLookupService;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.support.fixture.ExerciseFixture;
import umc.cockple.demo.support.fixture.MemberFixture;
import umc.cockple.demo.support.fixture.PartyFixture;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 운영 서버처럼 JVM 시간대가 UTC여도, 운동 시간은 한국 시간으로 판정해야 한다. */
@ExtendWith(MockitoExtension.class)
@DisplayName("운동 시간 판정 - JVM 시간대가 UTC인 경우")
class ExerciseKoreaTimeTest {

    @Mock private MemberPartyLookupService memberPartyLookupService;
    @Mock private ExerciseParticipationRepository exerciseParticipationRepository;

    @InjectMocks private ExerciseValidator exerciseValidator;

    private TimeZone originalTimeZone;
    private LocalDateTime oneHourAgoInKorea;
    private Member manager;
    private Party party;

    @BeforeEach
    void setUp() {
        originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        oneHourAgoInKorea = LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusHours(1);

        manager = MemberFixture.createMember("모임장", Gender.MALE, Level.A, 1001L);
        ReflectionTestUtils.setField(manager, "id", 1L);
        party = PartyFixture.createParty("테스트 모임", manager.getId(),
                PartyFixture.createPartyAddr("서울특별시", "강남구"));
    }

    @AfterEach
    void restoreTimeZone() {
        TimeZone.setDefault(originalTimeZone);
    }

    @Test
    @DisplayName("한 시간 전에 끝난 운동은 종료되었다")
    void endedExercise() {
        Exercise exercise = exerciseAt(oneHourAgoInKorea.toLocalDate(), LocalTime.MIN,
                oneHourAgoInKorea.toLocalTime());

        assertThat(exercise.isAlreadyEnded()).isTrue();
    }

    @Test
    @DisplayName("한 시간 전에 시작한 운동은 시작되었다")
    void startedExercise() {
        Exercise exercise = exerciseAt(oneHourAgoInKorea.toLocalDate(), oneHourAgoInKorea.toLocalTime(), null);

        assertThat(exercise.isAlreadyStarted()).isTrue();
    }

    @Test
    @DisplayName("한 시간 전 시각으로는 운동을 만들 수 없다")
    void createInPast() {
        ExerciseCreateCommand command = ExerciseCreateCommand.builder()
                .date(oneHourAgoInKorea.toLocalDate())
                .startTime(oneHourAgoInKorea.toLocalTime())
                .endTime(LocalTime.MAX)
                .build();

        assertPastTimeRejected(() -> exerciseValidator.validateCreateExercise(manager.getId(), command, party));
    }

    @Test
    @DisplayName("한 시간 전 시각으로는 운동을 수정할 수 없다")
    void updateToPast() {
        Exercise exercise = exerciseAt(LocalDate.of(2099, 12, 31), LocalTime.of(10, 0), LocalTime.of(12, 0));
        ExerciseUpdateCommand command = ExerciseUpdateCommand.builder()
                .date(oneHourAgoInKorea.toLocalDate())
                .startTime(oneHourAgoInKorea.toLocalTime())
                .endTime(LocalTime.MAX)
                .build();

        assertPastTimeRejected(() -> exerciseValidator.validateUpdateExercise(exercise, manager, command));
    }

    private Exercise exerciseAt(LocalDate date, LocalTime startTime, LocalTime endTime) {
        Exercise exercise = ExerciseFixture.createOngoingExercise(party, true, false);
        ReflectionTestUtils.setField(exercise, "date", date);
        ReflectionTestUtils.setField(exercise, "startTime", startTime);
        ReflectionTestUtils.setField(exercise, "endTime", endTime);
        return exercise;
    }

    private void assertPastTimeRejected(Runnable validation) {
        assertThatThrownBy(validation::run)
                .isInstanceOfSatisfying(ExerciseException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(ExerciseErrorCode.PAST_TIME_NOT_ALLOWED));
    }
}
