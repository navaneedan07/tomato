package com.tomato.dispatch.service;

import com.tomato.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.actuate.health.Status;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DispatchHealthTest {
    @Test
    @SuppressWarnings("unchecked")
    void apiRequiresFreshConsumerSampleWithoutOpeningBrokerConnection() {
        var config = new AppProperties();
        config.getDispatch().setWorkerEnabled(false);
        var broker = mock(RabbitTemplate.class);
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String,String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn(null, "0", "12", null);
        var probe = new DispatchHealth(broker, redis, config);
        probe.sample();
        var health = new DispatchHealth.ConsumerIndicator(probe);
        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.health().getStatus()).isEqualTo(Status.UP);
        assertThat(health.health().getDetails()).containsEntry("queued", 12);
        assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
        verifyNoInteractions(broker);
    }
}
