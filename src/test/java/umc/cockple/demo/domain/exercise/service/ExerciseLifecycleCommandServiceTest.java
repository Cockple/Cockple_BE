package umc.cockple.demo.domain.exercise.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.exercise.enums.ExerciseMemberShipStatus;
import umc.cockple.demo.domain.exercise.events.ExerciseDeletedEvent;
import umc.cockple.demo.domain.exercise.events.ExerciseAttendanceChangedEvent;
import umc.cockple.demo.domain.exercise.events.ExerciseUpdatedEvent;
import umc.cockple.demo.domain.exercise.exception.ExerciseErrorCode;
import umc.cockple.demo.domain.exercise.exception.ExerciseException;
import umc.cockple.demo.domain.exercise.repository.ExerciseRepository;
import umc.cockple.demo.domain.exercise.service.command.ExerciseLifecycleCommandService;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCreateAddressCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseCreateCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateAddressCommand;
import umc.cockple.demo.domain.exercise.service.command.model.ExerciseUpdateCommand;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseCreateResult;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseDeleteResult;
import umc.cockple.demo.domain.exercise.service.command.result.ExerciseUpdateResult;
import umc.cockple.demo.domain.exercise.service.support.publisher.GameBoardRosterEventPublisher;
import umc.cockple.demo.domain.exercise.service.support.reader.ExerciseReader;
import umc.cockple.demo.domain.exercise.service.support.calculator.ExerciseParticipantPositionCalculator;
import umc.cockple.demo.domain.member.service.query.lookup.MemberLookupService;
import umc.cockple.demo.domain.party.service.query.lookup.PartyLookupService;
import umc.cockple.demo.domain.game.events.GameBoardMembersChangedEvent;
import umc.cockple.demo.domain.member.domain.Member;
import umc.cockple.demo.domain.exercise.repository.ExerciseParticipationRepository;
import umc.cockple.demo.domain.member.repository.MemberPartyRepository;
import umc.cockple.demo.domain.member.service.query.lookup.MemberPartyLookupService;
import umc.cockple.demo.domain.party.domain.Party;
import umc.cockple.demo.domain.party.exception.PartyErrorCode;
import umc.cockple.demo.domain.party.exception.PartyException;
import umc.cockple.demo.global.enums.Gender;
import umc.cockple.demo.global.enums.Level;
import umc.cockple.demo.global.enums.Role;
import umc.cockple.demo.support.fixture.MemberFixture;
import umc.cockple.demo.support.fixture.PartyFixture;
import umc.cockple.demo.support.fixture.GuestFixture;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
@DisplayName("ExerciseLifecycleCommandService")
class ExerciseLifecycleCommandServiceTest {

    // 인프라 의존성만 Mock
    @Mock private ExerciseRepository exerciseRepository;
    @Mock private MemberPartyRepository memberPartyRepository;
    @Mock private ExerciseParticipationRepository exerciseParticipationRepository;
    @Mock private ExerciseReader exerciseReader;
    @Mock private MemberLookupService memberLookupService;
    @Mock private PartyLookupService partyLookupService;
    @Mock private ApplicationEventPublisher eventPublisher;

    private ExerciseLifecycleCommandService exerciseLifecycleCommandService;

    private Member manager;
    private Party party;

    @BeforeEach
    void setUp() {
        ExerciseValidator exerciseValidator = new ExerciseValidator(
                new MemberPartyLookupService(memberPartyRepository), exerciseParticipationRepository);
        exerciseLifecycleCommandService = new ExerciseLifecycleCommandService(
                exerciseRepository,
                exerciseReader,
                memberLookupService,
                partyLookupService,
                eventPublisher,
                exerciseValidator,
                new ExerciseWaitingPromotionService(
                        new ExerciseParticipantPositionCalculator(),
                        eventPublisher,
                        new GameBoardRosterEventPublisher(eventPublisher)));

        manager = MemberFixture.createMember("모임장", Gender.MALE, Level.A, 1001L);
        ReflectionTestUtils.setField(manager, "id", 1L);

        party = PartyFixture.createParty("테스트 모임", manager.getId(),
                PartyFixture.createPartyAddr("서울특별시", "강남구"));
        ReflectionTestUtils.setField(party, "id", 10L);

        lenient().when(partyLookupService.findByIdOrThrow(party.getId())).thenReturn(party);
        lenient().when(memberLookupService.findByIdOrThrow(manager.getId())).thenReturn(manager);
    }

    @Nested
    @DisplayName("createExercise")
    class CreateExercise {

        private ExerciseCreateCommand validCommand;
        private ExerciseCreateAddressCommand validAddressCommand;

        @BeforeEach
        void setUp() {
            validCommand = ExerciseCreateCommand.builder()
                    .date(LocalDate.of(2099, 12, 31))
                    .startTime(LocalTime.of(10, 0))
                    .endTime(LocalTime.of(12, 0))
                    .maxCapacity(10)
                    .partyGuestAccept(true)
                    .outsideGuestAccept(false)
                    .build();
            validAddressCommand = ExerciseCreateAddressCommand.builder()
                    .buildingName("테스트 체육관")
                    .roadAddress("서울특별시 강남구 테헤란로 1")
                    .latitude(37.5)
                    .longitude(127.0)
                    .build();
        }

        @Nested
        @DisplayName("성공 케이스")
        class Success {

            @Test
            @DisplayName("모임장이 정상 요청하면 운동이 저장되고 Response를 반환한다")
            void ownerCreatesExercise_success() {
                // given: 모임장(ownerId 일치)이므로 권한 통과, 매니저 role stub은 불필요
                Exercise savedExercise = Exercise.builder()
                        .date(validCommand.date())
                        .startTime(validCommand.startTime())
                        .endTime(validCommand.endTime())
                        .maxCapacity(10)
                        .partyGuestAccept(true)
                        .outsideGuestAccept(false)
                        .build();
                ReflectionTestUtils.setField(savedExercise, "id", 100L);
                ReflectionTestUtils.setField(savedExercise.getGameBoard(), "id", 500L);

                given(exerciseRepository.save(any(Exercise.class))).willReturn(savedExercise);

                // when
                ExerciseCreateResult result = exerciseLifecycleCommandService.createExercise(
                        party.getId(), manager.getId(), validCommand, validAddressCommand);

                // then
                assertThat(result.exerciseId()).isEqualTo(100L);
                assertThat(result.gameBoardId()).isEqualTo(500L);
                ArgumentCaptor<Exercise> exerciseCaptor = ArgumentCaptor.forClass(Exercise.class);
                then(exerciseRepository).should().save(exerciseCaptor.capture());
                assertThat(exerciseCaptor.getValue().getGameBoard()).isNotNull();
                assertThat(exerciseCaptor.getValue().getGameHostId()).isEqualTo(manager.getId());
            }

            @Test
            @DisplayName("부모임장도 운동을 생성할 수 있다")
            void subManagerCreatesExercise_success() {
                // given
                Member subManager = MemberFixture.createMember("부모임장", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(subManager, "id", 2L);
                given(memberLookupService.findByIdOrThrow(subManager.getId())).willReturn(subManager);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(true);

                Exercise savedExercise = Exercise.builder()
                        .date(validCommand.date())
                        .startTime(validCommand.startTime())
                        .endTime(validCommand.endTime())
                        .maxCapacity(10)
                        .partyGuestAccept(true)
                        .outsideGuestAccept(false)
                        .build();
                ReflectionTestUtils.setField(savedExercise, "id", 200L);

                given(exerciseRepository.save(any(Exercise.class))).willReturn(savedExercise);

                // when
                ExerciseCreateResult result = exerciseLifecycleCommandService.createExercise(
                        party.getId(), subManager.getId(), validCommand, validAddressCommand);

                // then
                assertThat(result.exerciseId()).isEqualTo(200L);
            }
        }

        @Nested
        @DisplayName("실패 케이스")
        class Failure {

            @Test
            @DisplayName("비활성화된 파티면 PartyException(PARTY_IS_DELETED)을 던진다")
            void inactiveParty_throwsException() {
                party.delete(); // 실제 도메인 메서드 호출

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.createExercise(
                                party.getId(), manager.getId(), validCommand, validAddressCommand))
                        .isInstanceOf(PartyException.class)
                        .satisfies(e -> assertThat(((PartyException) e).getCode())
                                .isEqualTo(PartyErrorCode.PARTY_IS_DELETED));
            }

            @Test
            @DisplayName("일반 멤버가 생성 시 ExerciseException(INSUFFICIENT_PERMISSION)을 던진다")
            void normalMember_throwsException() {
                Member normalMember = MemberFixture.createMember("일반멤버", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(normalMember, "id", 2L);
                given(memberLookupService.findByIdOrThrow(normalMember.getId())).willReturn(normalMember);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(false);

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.createExercise(
                                party.getId(), normalMember.getId(), validCommand, validAddressCommand))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.INSUFFICIENT_PERMISSION));
            }

            @Test
            @DisplayName("시작 시간이 종료 시간 이후면 ExerciseException(INVALID_EXERCISE_TIME)을 던진다")
            void invalidExerciseTime_throwsException() {
                // given: 모임장 권한 통과 후 시간 검증에서 실패
                ExerciseCreateCommand invalidTimeCommand = ExerciseCreateCommand.builder()
                        .date(LocalDate.of(2099, 12, 31))
                        .startTime(LocalTime.of(12, 0))
                        .endTime(LocalTime.of(10, 0))
                        .maxCapacity(10)
                        .partyGuestAccept(true)
                        .outsideGuestAccept(false)
                        .build();

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.createExercise(
                                party.getId(), manager.getId(), invalidTimeCommand, validAddressCommand))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.INVALID_EXERCISE_TIME));
            }

            @Test
            @DisplayName("과거 시간이면 ExerciseException(PAST_TIME_NOT_ALLOWED)을 던진다")
            void pastTime_throwsException() {
                // given: 모임장 권한 통과 후 시간 검증에서 실패
                ExerciseCreateCommand pastCommand = ExerciseCreateCommand.builder()
                        .date(LocalDate.of(2000, 1, 1))
                        .startTime(LocalTime.of(10, 0))
                        .endTime(LocalTime.of(12, 0))
                        .maxCapacity(10)
                        .partyGuestAccept(true)
                        .outsideGuestAccept(false)
                        .build();

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.createExercise(
                                party.getId(), manager.getId(), pastCommand, validAddressCommand))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.PAST_TIME_NOT_ALLOWED));
            }
        }
    }

    @Nested
    @DisplayName("deleteExercise")
    class DeleteExercise {

        private Exercise exercise;

        @BeforeEach
        void setUp() {
            exercise = Exercise.builder()
                    .date(LocalDate.of(2099, 12, 31))
                    .startTime(LocalTime.of(10, 0))
                    .endTime(LocalTime.of(12, 0))
                    .maxCapacity(10)
                    .partyGuestAccept(true)
                    .outsideGuestAccept(false)
                    .build();
            ReflectionTestUtils.setField(exercise, "id", 100L);
            party.addExercise(exercise);
            lenient().when(exerciseReader.findByIdOrThrow(exercise.getId())).thenReturn(exercise);
        }

        @Nested
        @DisplayName("성공 케이스")
        class Success {

            @Test
            @DisplayName("모임장이 운동을 삭제하면 deletedExerciseId를 반환한다")
            void ownerDeletesExercise_success() {
                // given: party.ownerId == manager.id 이므로 권한 통과

                // when
                ExerciseDeleteResult result = exerciseLifecycleCommandService.deleteExercise(exercise.getId(), manager.getId());

                // then
                assertThat(result.deletedExerciseId()).isEqualTo(100L);
                assertThat(party.getExerciseCount()).isZero();
                then(exerciseRepository).should().delete(exercise);
            }

            @ParameterizedTest
            @ValueSource(booleans = {false, true})
            @DisplayName("운동 삭제 알림은 요청자의 참여 여부와 관계없이 다른 참여자들에게만 발송한다")
            void deleteExercise_publishesDeletedEvent(boolean actorParticipates) {
                // given: 운동에 참여자 2명 존재
                Member p1 = MemberFixture.createMember("참여자1", Gender.MALE, Level.B, 2001L);
                ReflectionTestUtils.setField(p1, "id", 20L);
                Member p2 = MemberFixture.createMember("참여자2", Gender.FEMALE, Level.C, 2002L);
                ReflectionTestUtils.setField(p2, "id", 30L);
                exercise.addParticipation(p1, ExerciseMemberShipStatus.PARTY_MEMBER);
                exercise.addParticipation(p2, ExerciseMemberShipStatus.PARTY_MEMBER);
                if (actorParticipates) {
                    exercise.addParticipation(manager, ExerciseMemberShipStatus.PARTY_MEMBER);
                }

                // when
                exerciseLifecycleCommandService.deleteExercise(exercise.getId(), manager.getId());

                // then
                ArgumentCaptor<ExerciseDeletedEvent> captor = ArgumentCaptor.forClass(ExerciseDeletedEvent.class);
                then(eventPublisher).should().publishEvent(captor.capture());

                ExerciseDeletedEvent event = captor.getValue();
                assertThat(event.exerciseId()).isEqualTo(100L);
                assertThat(event.partyId()).isEqualTo(party.getId());
                assertThat(event.partyName()).isEqualTo(party.getPartyName());
                assertThat(event.exerciseDate()).isEqualTo(LocalDate.of(2099, 12, 31));
                assertThat(event.recipientMemberIds()).containsExactlyInAnyOrder(20L, 30L);
            }

            @Test
            @DisplayName("부모임장도 운동을 삭제할 수 있다")
            void subManagerDeletesExercise_success() {
                // given
                Member subManager = MemberFixture.createMember("부모임장", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(subManager, "id", 2L);
                given(memberLookupService.findByIdOrThrow(subManager.getId())).willReturn(subManager);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(true);

                // when
                ExerciseDeleteResult result = exerciseLifecycleCommandService.deleteExercise(exercise.getId(), subManager.getId());

                // then
                assertThat(result.deletedExerciseId()).isEqualTo(100L);
                assertThat(party.getExerciseCount()).isZero();
                then(exerciseRepository).should().delete(exercise);
            }
        }

        @Nested
        @DisplayName("실패 케이스")
        class Failure {

            @Test
            @DisplayName("일반 멤버가 삭제 시 ExerciseException(INSUFFICIENT_PERMISSION)을 던진다")
            void normalMember_throwsException() {
                Member normalMember = MemberFixture.createMember("일반멤버", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(normalMember, "id", 2L);
                given(memberLookupService.findByIdOrThrow(normalMember.getId())).willReturn(normalMember);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(false);

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.deleteExercise(exercise.getId(), normalMember.getId()))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.INSUFFICIENT_PERMISSION));
            }
        }
    }

    @Nested
    @DisplayName("updateExercise")
    class UpdateExercise {

        private Exercise exercise;
        private ExerciseUpdateCommand validCommand;
        private ExerciseUpdateAddressCommand validAddressCommand;

        @BeforeEach
        void setUp() {
            exercise = Exercise.builder()
                    .date(LocalDate.of(2099, 12, 31))
                    .startTime(LocalTime.of(10, 0))
                    .endTime(LocalTime.of(12, 0))
                    .maxCapacity(10)
                    .partyGuestAccept(true)
                    .outsideGuestAccept(false)
                    .build();
            ReflectionTestUtils.setField(exercise, "id", 100L);
            exercise.setParty(party);
            lenient().when(exerciseReader.findByIdForUpdateOrThrow(exercise.getId())).thenReturn(exercise);

            validCommand = ExerciseUpdateCommand.builder()
                    .date(LocalDate.of(2099, 12, 31))
                    .startTime(LocalTime.of(11, 0))
                    .endTime(LocalTime.of(13, 0))
                    .maxCapacity(12)
                    .partyGuestAccept(false)
                    .outsideGuestAccept(true)
                    .notice("공지사항")
                    .build();
            validAddressCommand = ExerciseUpdateAddressCommand.builder()
                    .buildingName("수정된 체육관")
                    .roadAddress("서울특별시 강남구 테헤란로 2")
                    .latitude(37.6)
                    .longitude(127.1)
                    .build();
        }

        @Nested
        @DisplayName("성공 케이스")
        class Success {

            @ParameterizedTest
            @ValueSource(ints = {1, 2, 3, 4, 5})
            @DisplayName("정원 증가로 새로 확정된 회원과 게스트 등록자에게만 참석 전환 알림을 보낸다")
            void capacityChangeNotifiesOnlyPromotedParticipants(int capacity) {
                ReflectionTestUtils.setField(exercise, "maxCapacity", 2);
                var confirmed = exercise.addParticipation(manager, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(confirmed, "createdAt", LocalDate.of(2099, 1, 1).atStartOfDay());
                Member second = MemberFixture.createMember("확정 회원", Gender.MALE, Level.B, 2001L);
                ReflectionTestUtils.setField(second, "id", 20L);
                var secondParticipation = exercise.addParticipation(second, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(secondParticipation, "createdAt", LocalDate.of(2099, 1, 2).atStartOfDay());
                var guest = GuestFixture.createGuest(exercise, 99L, "대기 게스트", Gender.FEMALE);
                ReflectionTestUtils.setField(guest, "id", 30L);
                ReflectionTestUtils.setField(guest, "createdAt", LocalDate.of(2099, 1, 3).atStartOfDay());
                Member waiting = MemberFixture.createMember("대기 회원", Gender.MALE, Level.B, 2002L);
                ReflectionTestUtils.setField(waiting, "id", 30L);
                var waitingParticipation = exercise.addParticipation(waiting, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(waitingParticipation, "createdAt", LocalDate.of(2099, 1, 4).atStartOfDay());
                ExerciseUpdateCommand command = ExerciseUpdateCommand.builder()
                        .maxCapacity(capacity)
                        .build();

                exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), manager.getId(), command, validAddressCommand);

                int expectedPromotions = Math.max(0, Math.min(capacity, 4) - 2);
                ArgumentCaptor<ExerciseAttendanceChangedEvent> captor =
                        ArgumentCaptor.forClass(ExerciseAttendanceChangedEvent.class);
                then(eventPublisher).should(times(expectedPromotions)).publishEvent(captor.capture());
                if (expectedPromotions > 0) {
                    var guestEvent = captor.getAllValues().get(0);
                    assertThat(guestEvent.recipientMemberIds()).containsExactly(99L);
                    assertThat(guestEvent.guestName()).isEqualTo("대기 게스트");
                    assertThat(guestEvent.subjectMemberId()).isNull();
                }
                if (expectedPromotions > 1) {
                    var memberEvent = captor.getAllValues().get(1);
                    assertThat(memberEvent.recipientMemberIds()).containsExactly(30L);
                    assertThat(memberEvent.subjectMemberId()).isEqualTo(30L);
                    assertThat(memberEvent.guestName()).isNull();
                }
            }

            @ParameterizedTest
            @ValueSource(ints = {2, 3})
            @DisplayName("정원 증가로 승격자가 생겼을 때만 게임판 명단 변경 이벤트를 발행한다")
            void capacityChangePublishesRosterEventOnlyWhenPromoted(int capacity) {
                ReflectionTestUtils.setField(exercise, "maxCapacity", 2);
                var first = exercise.addParticipation(manager, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(first, "createdAt", LocalDate.of(2099, 1, 1).atStartOfDay());
                Member second = MemberFixture.createMember("확정 회원", Gender.MALE, Level.B, 2001L);
                ReflectionTestUtils.setField(second, "id", 20L);
                var secondParticipation = exercise.addParticipation(second, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(secondParticipation, "createdAt", LocalDate.of(2099, 1, 2).atStartOfDay());
                Member waiting = MemberFixture.createMember("대기 회원", Gender.MALE, Level.B, 2002L);
                ReflectionTestUtils.setField(waiting, "id", 30L);
                var waitingParticipation = exercise.addParticipation(waiting, ExerciseMemberShipStatus.PARTY_MEMBER);
                ReflectionTestUtils.setField(waitingParticipation, "createdAt", LocalDate.of(2099, 1, 3).atStartOfDay());
                ExerciseUpdateCommand command = ExerciseUpdateCommand.builder()
                        .maxCapacity(capacity)
                        .build();

                exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), manager.getId(), command, validAddressCommand);

                int expectedRosterEvents = capacity > 2 ? 1 : 0;
                ArgumentCaptor<GameBoardMembersChangedEvent> captor =
                        ArgumentCaptor.forClass(GameBoardMembersChangedEvent.class);
                then(eventPublisher).should(times(expectedRosterEvents)).publishEvent(captor.capture());
                if (expectedRosterEvents > 0) {
                    assertThat(captor.getValue().actorMemberId()).isEqualTo(manager.getId());
                }
            }

            @Test
            @DisplayName("모임장이 운동을 수정하면 Response를 반환한다")
            void ownerUpdatesExercise_success() {
                // when
                ExerciseUpdateResult result = exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), manager.getId(), validCommand, validAddressCommand);

                // then
                assertThat(result.exerciseId()).isEqualTo(100L);
                assertThat(exercise.getPartyGuestAccept()).isFalse();
                assertThat(exercise.getOutsideGuestAccept()).isTrue();
                then(exerciseRepository).should().flush();
            }

            @ParameterizedTest
            @ValueSource(booleans = {false, true})
            @DisplayName("운동 수정 알림은 요청자의 참여 여부와 관계없이 다른 참여자들에게만 발송한다")
            void updateExercise_publishesUpdatedEvent(boolean actorParticipates) {
                // given: 운동에 참여자 2명 존재
                Member p1 = MemberFixture.createMember("참여자1", Gender.MALE, Level.B, 2001L);
                ReflectionTestUtils.setField(p1, "id", 20L);
                Member p2 = MemberFixture.createMember("참여자2", Gender.FEMALE, Level.C, 2002L);
                ReflectionTestUtils.setField(p2, "id", 30L);
                exercise.addParticipation(p1, ExerciseMemberShipStatus.PARTY_MEMBER);
                exercise.addParticipation(p2, ExerciseMemberShipStatus.PARTY_MEMBER);
                if (actorParticipates) {
                    exercise.addParticipation(manager, ExerciseMemberShipStatus.PARTY_MEMBER);
                }

                // when
                exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), manager.getId(), validCommand, validAddressCommand);

                // then
                ArgumentCaptor<ExerciseUpdatedEvent> captor = ArgumentCaptor.forClass(ExerciseUpdatedEvent.class);
                then(eventPublisher).should().publishEvent(captor.capture());

                ExerciseUpdatedEvent event = captor.getValue();
                assertThat(event.exerciseId()).isEqualTo(100L);
                assertThat(event.partyId()).isEqualTo(party.getId());
                assertThat(event.recipientMemberIds()).containsExactlyInAnyOrder(20L, 30L);
            }

            @Test
            @DisplayName("부모임장도 운동을 수정할 수 있다")
            void subManagerUpdatesExercise_success() {
                // given
                Member subManager = MemberFixture.createMember("부모임장", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(subManager, "id", 2L);
                given(memberLookupService.findByIdOrThrow(subManager.getId())).willReturn(subManager);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), subManager.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(true);

                // when
                ExerciseUpdateResult result = exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), subManager.getId(), validCommand, validAddressCommand);

                // then
                assertThat(result.exerciseId()).isEqualTo(100L);
                then(exerciseRepository).should().flush();
            }

            @Test
            @DisplayName("게스트 허용 옵션이 null이면 기존 설정을 유지한다")
            void nullGuestPolicyFields_keepExistingValues() {
                // given
                ExerciseUpdateCommand partialCommand = ExerciseUpdateCommand.builder()
                        .notice("공지사항만 수정")
                        .build();
                // when
                ExerciseUpdateResult result = exerciseLifecycleCommandService.updateExercise(
                        exercise.getId(), manager.getId(), partialCommand, null);

                // then
                assertThat(result.exerciseId()).isEqualTo(100L);
                assertThat(exercise.getPartyGuestAccept()).isTrue();
                assertThat(exercise.getOutsideGuestAccept()).isFalse();
                assertThat(exercise.getNotice()).isEqualTo("공지사항만 수정");
                then(exerciseRepository).should().flush();
            }
        }

        @Nested
        @DisplayName("실패 케이스")
        class Failure {

            @Test
            @DisplayName("일반 멤버가 수정 시 ExerciseException(INSUFFICIENT_PERMISSION)을 던진다")
            void normalMember_throwsException() {
                Member normalMember = MemberFixture.createMember("일반멤버", Gender.FEMALE, Level.B, 1002L);
                ReflectionTestUtils.setField(normalMember, "id", 2L);
                given(memberLookupService.findByIdOrThrow(normalMember.getId())).willReturn(normalMember);

                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_MANAGER))
                        .willReturn(false);
                given(memberPartyRepository.existsByPartyIdAndMemberIdAndRole(party.getId(), normalMember.getId(), Role.PARTY_SUBMANAGER))
                        .willReturn(false);

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.updateExercise(
                                exercise.getId(), normalMember.getId(), validCommand, validAddressCommand))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.INSUFFICIENT_PERMISSION));
            }

            @Test
            @DisplayName("이미 시작된 운동이면 ExerciseException(EXERCISE_ALREADY_STARTED_UPDATE)을 던진다")
            void alreadyStarted_throwsException() {
                // given: 과거 날짜로 설정된 운동 (이미 시작됨)
                Exercise startedExercise = Exercise.builder()
                        .date(LocalDate.of(2000, 1, 1))
                        .startTime(LocalTime.of(10, 0))
                        .endTime(LocalTime.of(12, 0))
                        .maxCapacity(10)
                        .partyGuestAccept(true)
                        .outsideGuestAccept(false)
                        .build();
                ReflectionTestUtils.setField(startedExercise, "id", 200L);
                startedExercise.setParty(party);
                given(exerciseReader.findByIdForUpdateOrThrow(startedExercise.getId())).willReturn(startedExercise);

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.updateExercise(
                                startedExercise.getId(), manager.getId(), validCommand, validAddressCommand))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.EXERCISE_ALREADY_STARTED_UPDATE));
            }

            @Test
            @DisplayName("시작 시간이 종료 시간 이후면 ExerciseException(INVALID_EXERCISE_TIME)을 던진다")
            void invalidTime_throwsException() {
                ExerciseUpdateCommand invalidTimeCommand = ExerciseUpdateCommand.builder()
                        .date(LocalDate.of(2099, 12, 31))
                        .startTime(LocalTime.of(13, 0))
                        .endTime(LocalTime.of(11, 0))
                        .build();

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.updateExercise(
                                exercise.getId(), manager.getId(), invalidTimeCommand, null))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.INVALID_EXERCISE_TIME));
            }

            @Test
            @DisplayName("과거 날짜로 수정 시 ExerciseException(PAST_TIME_NOT_ALLOWED)을 던진다")
            void pastDate_throwsException() {
                ExerciseUpdateCommand pastDateCommand = ExerciseUpdateCommand.builder()
                        .date(LocalDate.of(2000, 1, 1))
                        .startTime(LocalTime.of(10, 0))
                        .endTime(LocalTime.of(12, 0))
                        .build();

                assertThatThrownBy(() ->
                        exerciseLifecycleCommandService.updateExercise(
                                exercise.getId(), manager.getId(), pastDateCommand, null))
                        .isInstanceOf(ExerciseException.class)
                        .satisfies(e -> assertThat(((ExerciseException) e).getCode())
                                .isEqualTo(ExerciseErrorCode.PAST_TIME_NOT_ALLOWED));
            }
        }
    }
}
