package umc.cockple.demo.domain.game.presentation.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import umc.cockple.demo.domain.game.enums.CourtStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GameBoardDTO.Response")
class GameBoardDTOTest {

    @Test
    @DisplayName("forBroadcast는 코트 수와 코트 및 대기열 정보를 유지한다")
    void forBroadcast_preservesSharedBoardData() {
        GameBoardDTO.CourtInfo court = new GameBoardDTO.CourtInfo(10L, 1, "1번", CourtStatus.EMPTY, null);
        GameBoardDTO.WaitingInfo waiting = new GameBoardDTO.WaitingInfo(50L, 1, List.of());
        GameBoardDTO.Response original = new GameBoardDTO.Response(true, 1, List.of(court), List.of(waiting));

        GameBoardDTO.BroadcastResponse broadcast = original.forBroadcast();

        assertThat(original.isGameHost()).isTrue();
        assertThat(broadcast.courtCount()).isEqualTo(1);
        assertThat(broadcast.courts()).isEqualTo(original.courts());
        assertThat(broadcast.waitings()).isEqualTo(original.waitings());
    }
}
