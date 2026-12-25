package umc.cockple.demo.domain.exercise.service.support.publisher;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.game.events.GameBoardMembersChangedEvent;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("GameBoardRosterEventPublisher")
class GameBoardRosterEventPublisherTest {

    @Mock private ApplicationEventPublisher eventPublisher;
    @InjectMocks private GameBoardRosterEventPublisher publisher;

    @Test
    @DisplayName("운동의 게임판 id와 요청자 id로 명단 변경 이벤트를 발행한다")
    void publishMembersChanged_publishesMembersOnlyEvent() {
        Exercise exercise = Exercise.builder()
                .date(LocalDate.of(2099, 12, 31))
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(12, 0))
                .maxCapacity(10)
                .build();
        ReflectionTestUtils.setField(exercise.getGameBoard(), "id", 50L);

        publisher.publishMembersChanged(exercise, 7L);

        verify(eventPublisher).publishEvent(GameBoardMembersChangedEvent.membersOnly(50L, 7L));
    }
}
