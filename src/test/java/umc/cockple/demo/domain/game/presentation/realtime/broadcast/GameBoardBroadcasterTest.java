package umc.cockple.demo.domain.game.presentation.realtime.broadcast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import umc.cockple.demo.domain.game.enums.CourtStatus;
import umc.cockple.demo.domain.game.presentation.dto.GameBoardDTO;
import umc.cockple.demo.domain.game.realtime.GameRealtimeProtocol;
import umc.cockple.demo.domain.game.repository.redis.GameBoardSubscriber;
import umc.cockple.demo.domain.game.repository.redis.GameBoardSubscriptionStore;
import umc.cockple.demo.global.realtime.publish.RealtimeMessagePublisher;
import umc.cockple.demo.global.realtime.publish.RealtimePublishResult;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
@DisplayName("GameBoardBroadcaster")
class GameBoardBroadcasterTest {

    @Mock private GameBoardSubscriptionStore subscriptionStore;
    @Mock private RealtimeMessagePublisher realtimeMessagePublisher;

    @InjectMocks private GameBoardBroadcaster gameBoardBroadcaster;

    private static final Long BOARD_ID = 1L;
    private static final GameBoardDTO.Response BOARD_DATA =
            new GameBoardDTO.Response(true, 0, List.of(), List.of());
    private static final Object MEMBERS_DATA = new Object();

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("BOARD_UPDATED 브로드캐스트 JSON은 진행자 여부와 관계없이 isGameHost만 제외한다")
    void omitsGameHostFromBroadcast(boolean isGameHost) {
        GameBoardDTO.Response board = new GameBoardDTO.Response(isGameHost, 1,
                List.of(new GameBoardDTO.CourtInfo(10L, 1, "1번 코트", CourtStatus.EMPTY, null)),
                List.of(new GameBoardDTO.WaitingInfo(50L, 1, List.of())));
        given(subscriptionStore.getSubscribers(BOARD_ID))
                .willReturn(Set.of(new GameBoardSubscriber(20L, "session-b")));
        given(realtimeMessagePublisher.publishToSession(any(), any(), any(), any(), any()))
                .willReturn(new RealtimePublishResult(1, 1));

        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 0L, board, null);

        ArgumentCaptor<Object> data = ArgumentCaptor.forClass(Object.class);
        then(realtimeMessagePublisher).should().publishToSession(
                eq(20L), eq("session-b"), eq(GameRealtimeProtocol.DOMAIN),
                eq(GameRealtimeProtocol.TYPE_BOARD_UPDATED), data.capture());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode broadcast = mapper.valueToTree(data.getValue());
        ObjectNode expected = mapper.valueToTree(board);
        expected.remove("isGameHost");
        assertThat(broadcast.has("isGameHost")).isFalse();
        assertThat(broadcast).isEqualTo(expected);
    }

    @Test
    @DisplayName("변경을 일으킨 세션은 제외하고, 나머지 구독 세션 각각에 세션 단위로 발행한다")
    void broadcastPerSessionExcludingActor() {
        GameBoardSubscriber actor = new GameBoardSubscriber(10L, "session-actor");
        GameBoardSubscriber otherTabSameMember = new GameBoardSubscriber(10L, "session-other-tab");
        GameBoardSubscriber anotherMember = new GameBoardSubscriber(20L, "session-b");
        given(subscriptionStore.getSubscribers(BOARD_ID))
                .willReturn(Set.of(actor, otherTabSameMember, anotherMember));
        given(realtimeMessagePublisher.publishToSession(any(), any(), any(), any(), any()))
                .willReturn(new RealtimePublishResult(1, 1));

        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 0L, BOARD_DATA, "session-actor");

        // 같은 회원의 다른 탭 세션에도 전달된다 (memberId가 아니라 sessionId로 제외하므로)
        then(realtimeMessagePublisher).should().publishToSession(
                eq(10L), eq("session-other-tab"),
                eq(GameRealtimeProtocol.DOMAIN), eq(GameRealtimeProtocol.TYPE_BOARD_UPDATED), eq(BOARD_DATA.forBroadcast()));
        then(realtimeMessagePublisher).should().publishToSession(
                eq(20L), eq("session-b"),
                eq(GameRealtimeProtocol.DOMAIN), eq(GameRealtimeProtocol.TYPE_BOARD_UPDATED), eq(BOARD_DATA.forBroadcast()));
        // 변경을 일으킨 세션에는 전달하지 않는다
        then(realtimeMessagePublisher).should(never()).publishToSession(
                eq(10L), eq("session-actor"), any(), any(), any());
    }

    @Test
    @DisplayName("새 보드를 발행한 뒤 도착한 이전 버전은 전송하지 않는다")
    void skipsOlderBoardAfterPublishingNewerRevision() {
        GameBoardSubscriber subscriber = new GameBoardSubscriber(10L, "session-1");
        GameBoardDTO.Response olderBoard = new GameBoardDTO.Response(true, 1, List.of(), List.of());
        given(subscriptionStore.getSubscribers(BOARD_ID)).willReturn(Set.of(subscriber));
        given(realtimeMessagePublisher.publishToSession(
                10L, "session-1", GameRealtimeProtocol.DOMAIN, GameRealtimeProtocol.TYPE_BOARD_UPDATED,
                BOARD_DATA.forBroadcast())).willReturn(new RealtimePublishResult(1, 1));

        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 11L, BOARD_DATA, null);
        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 10L, olderBoard, null);

        then(realtimeMessagePublisher).should().publishToSession(
                10L, "session-1", GameRealtimeProtocol.DOMAIN, GameRealtimeProtocol.TYPE_BOARD_UPDATED,
                BOARD_DATA.forBroadcast());
        then(realtimeMessagePublisher).shouldHaveNoMoreInteractions();
        then(subscriptionStore).should(times(1)).getSubscribers(BOARD_ID);
    }

    @Test
    @DisplayName("구독 세션이 없으면 발행하지 않는다")
    void noSubscribersNoPublish() {
        given(subscriptionStore.getSubscribers(BOARD_ID)).willReturn(Set.of());

        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 0L, BOARD_DATA, null);

        then(realtimeMessagePublisher).should(never()).publishToSession(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("excludedSessionId가 null이면(REST 경로) 모든 구독 세션에 발행한다")
    void restPathBroadcastsToAllSessions() {
        GameBoardSubscriber s1 = new GameBoardSubscriber(10L, "session-1");
        GameBoardSubscriber s2 = new GameBoardSubscriber(20L, "session-2");
        given(subscriptionStore.getSubscribers(BOARD_ID)).willReturn(Set.of(s1, s2));
        given(realtimeMessagePublisher.publishToSession(any(), any(), any(), any(), any()))
                .willReturn(new RealtimePublishResult(1, 1));

        gameBoardBroadcaster.broadcastBoardUpdate(BOARD_ID, 0L, BOARD_DATA, null);

        then(realtimeMessagePublisher).should().publishToSession(
                eq(10L), eq("session-1"), any(), any(), eq(BOARD_DATA.forBroadcast()));
        then(realtimeMessagePublisher).should().publishToSession(
                eq(20L), eq("session-2"), any(), any(), eq(BOARD_DATA.forBroadcast()));
    }

    @Test
    @DisplayName("REST 명단 변경은 요청자를 포함한 모든 구독 세션에 MEMBERS_UPDATED를 발행한다")
    void membersUpdateBroadcastsToAllSessions() {
        GameBoardSubscriber s1 = new GameBoardSubscriber(10L, "session-1");
        GameBoardSubscriber s2 = new GameBoardSubscriber(20L, "session-2");
        given(subscriptionStore.getSubscribers(BOARD_ID)).willReturn(Set.of(s1, s2));
        given(realtimeMessagePublisher.publishToSession(any(), any(), any(), any(), any()))
                .willReturn(new RealtimePublishResult(1, 1));

        gameBoardBroadcaster.broadcastMembersUpdate(BOARD_ID, MEMBERS_DATA, null);

        then(realtimeMessagePublisher).should().publishToSession(
                eq(10L), eq("session-1"), eq(GameRealtimeProtocol.DOMAIN),
                eq(GameRealtimeProtocol.TYPE_MEMBERS_UPDATED), eq(MEMBERS_DATA));
        then(realtimeMessagePublisher).should().publishToSession(
                eq(20L), eq("session-2"), eq(GameRealtimeProtocol.DOMAIN),
                eq(GameRealtimeProtocol.TYPE_MEMBERS_UPDATED), eq(MEMBERS_DATA));
    }
}
