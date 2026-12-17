package umc.cockple.demo.domain.exercise.service.support.publisher;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import umc.cockple.demo.domain.exercise.domain.Exercise;
import umc.cockple.demo.domain.game.events.GameBoardMembersChangedEvent;

@Component
@RequiredArgsConstructor
public class GameBoardRosterEventPublisher {

    private final ApplicationEventPublisher eventPublisher;

    public void publishMembersChanged(Exercise exercise, Long actorMemberId) {
        eventPublisher.publishEvent(GameBoardMembersChangedEvent.membersOnly(
                exercise.getGameBoard().getId(), actorMemberId));
    }
}
