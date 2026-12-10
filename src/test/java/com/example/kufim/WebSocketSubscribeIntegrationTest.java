package com.example.kufim;

import com.example.kufim.config.WaitingWebSocketConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * STOMP 구독 경로 검사.
 *
 * <p>보내는 쪽({@code WaitingRealtimePublisher})과 받는 쪽(구독 허용 목록)의 경로가
 * 어긋나면 메시지는 발행되지만 구독이 거부되어, 화면에서는 "실시간이 안 온다"로만
 * 보입니다. V11에서 공지·혼잡도를 축제 단위로 옮길 때 실제로 생긴 일이라
 * 경로를 테스트로 고정합니다.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebSocketSubscribeIntegrationTest {

    @Autowired WaitingWebSocketConfig config;

    /** {@code getInterceptors()}가 protected라 하위 클래스로 꺼냅니다. */
    private static final class Registration extends ChannelRegistration {
        List<ChannelInterceptor> captured() { return getInterceptors(); }
    }

    private ChannelInterceptor interceptor() {
        Registration registration = new Registration();
        config.configureClientInboundChannel(registration);
        List<ChannelInterceptor> captured = registration.captured();
        assertThat(captured).hasSize(1);
        return captured.get(0);
    }

    private Message<?> subscribe(String destination) {
        StompHeaderAccessor stomp = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        stomp.setDestination(destination);
        stomp.setSessionId("test-session");
        stomp.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], stomp.getMessageHeaders());
    }

    @Test
    void 축제_단위_공지와_혼잡도_구독을_허용한다() {
        ChannelInterceptor subject = interceptor();
        assertThat(subject.preSend(subscribe("/topic/festivals/1/notice"), null)).isNotNull();
        assertThat(subject.preSend(subscribe("/topic/festivals/42/congestion"), null)).isNotNull();
    }

    @Test
    void 부스_웨이팅_구독을_허용한다() {
        assertThat(interceptor().preSend(subscribe("/topic/booth/7/waiting"), null)).isNotNull();
    }

    @Test
    void 축제가_빠진_옛_경로는_거부한다() {
        ChannelInterceptor subject = interceptor();
        assertThatThrownBy(() -> subject.preSend(subscribe("/topic/notice"), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> subject.preSend(subscribe("/topic/congestion"), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void 허용_목록에_없는_경로는_거부한다() {
        ChannelInterceptor subject = interceptor();
        assertThatThrownBy(() -> subject.preSend(subscribe("/topic/admin/dashboard"), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> subject.preSend(subscribe("/topic/festivals/1/waiting"), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void 남의_대기표_구독은_토큰이_없으면_거부한다() {
        assertThatThrownBy(() -> interceptor()
                .preSend(subscribe("/topic/waiting/00000000-0000-4000-8000-000000000000"), null))
                .isInstanceOf(AccessDeniedException.class);
    }
}
