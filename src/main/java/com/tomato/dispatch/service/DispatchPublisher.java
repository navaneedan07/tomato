package com.tomato.dispatch.service;

import com.tomato.config.RabbitMqConfig;
import com.tomato.dispatch.dto.DispatchMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class DispatchPublisher {

    private static final Logger log = LoggerFactory.getLogger(DispatchPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public DispatchPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishDispatch(DispatchMessage message) {
        sendWithConfirm(RabbitMqConfig.DISPATCH_EXCHANGE, RabbitMqConfig.DISPATCH_ROUTING_KEY, message);
    }

    public void publishRetry(DispatchMessage message) {
        sendWithConfirm(RabbitMqConfig.DISPATCH_RETRY_EXCHANGE, RabbitMqConfig.DISPATCH_RETRY_ROUTING_KEY, message);
    }

    private void sendWithConfirm(String exchange, String routingKey, DispatchMessage message) {
        CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
        rabbitTemplate.convertAndSend(exchange, routingKey, message, msg -> {
            msg.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            return msg;
        }, correlationData);

        try {
            CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
            if (confirm == null || !confirm.isAck() || correlationData.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ broker did not confirm dispatch message for order " + message.orderId());
            }
        } catch (Exception ex) {
            log.error("Failed to confirm dispatch message for order {}: {}", message.orderId(), ex.getMessage());
            throw new IllegalStateException("Failed to publish dispatch message", ex);
        }
    }
}
