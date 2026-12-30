package umc.cockple.demo.domain.exercise.service.support.publisher;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.game.events.GameBoardMembersChangedEvent;

/**
 * 게임판 명단 변경 이벤트({@link GameBoardMembersChangedEvent}) 발행 전용 컴포넌트다.
 * 운동 수정, 삭제, 참여 등 그 밖의 운동 이벤트는 각 서비스가 {@code ApplicationEventPublisher}로 직접 발행한다.
 */
@Component
@RequiredArgsConstructor
public class GameBoardRosterEventPublisher {

    private final ApplicationEventPublisher eventPublisher;

    public void publishMembersChanged(Exercise exercise, Long actorMemberId) {
        eventPublisher.publishEvent(GameBoardMembersChangedEvent.membersOnly(
                exercise.getGameBoard().getId(), actorMemberId));
    }
}
