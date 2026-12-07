package com.moyz.adi.cs.ws;

import com.moyz.adi.common.cosntant.RedisKeyConstant;
import jakarta.annotation.Resource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 客服实时 WebSocket 与 Redis Pub/Sub 监听容器装配。
 */
@Configuration
@EnableWebSocket
public class CsWebSocketConfig implements WebSocketConfigurer {

    @Resource
    private CsCustomerWebSocketHandler customerWebSocketHandler;

    @Resource
    private CsAgentWebSocketHandler agentWebSocketHandler;

    @Resource
    private CsWsHandshakeInterceptor handshakeInterceptor;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(customerWebSocketHandler, "/ws/customer")
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns("*");

        registry.addHandler(agentWebSocketHandler, "/ws/agent")
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns("*");
    }

    @Bean
    @ConditionalOnBean(RedisConnectionFactory.class)
    public RedisMessageListenerContainer csWsRedisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            CsWsRedisBroadcaster broadcaster) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(broadcaster, new ChannelTopic(RedisKeyConstant.CS_WS_BROADCAST));
        return container;
    }
}
