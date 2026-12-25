package com.tomato.dispatch.service;

import com.tomato.config.AppProperties;
import com.tomato.config.RabbitMqConfig;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** One broker probe per worker, regardless of how many HTTP instances scale out. */
@Component
public class DispatchHealth {
    private static final String KEY = "tomato:dispatch:consumer-depth";
    private final RabbitTemplate broker;
    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public DispatchHealth(RabbitTemplate broker, StringRedisTemplate redis, AppProperties properties) {
        this.broker = broker;
        this.redis = redis;
        this.properties = properties;
    }

    @Scheduled(fixedDelay = 5000)
    public void sample() {
        if (!properties.getDispatch().isWorkerEnabled()) return;
        var queue = broker.execute(channel -> channel.queueDeclarePassive(RabbitMqConfig.DISPATCH_QUEUE));
        if (queue != null && queue.getConsumerCount() > 0) {
            redis.opsForValue().set(KEY, Integer.toString(queue.getMessageCount()), Duration.ofSeconds(30));
        }
    }

    public Integer depth() {
        String sample = redis.opsForValue().get(KEY);
        return sample == null ? null : Integer.valueOf(sample);
    }

    @Component("dispatchConsumer")
    @Profile("api")
    public static class ConsumerIndicator implements HealthIndicator {
        private final DispatchHealth probe;

        public ConsumerIndicator(DispatchHealth probe) {
            this.probe = probe;
        }

        @Override
        public Health health() {
            Integer depth = probe.depth();
            return depth == null ? Health.down().build() : Health.up().withDetail("queued", depth).build();
        }
    }
}
