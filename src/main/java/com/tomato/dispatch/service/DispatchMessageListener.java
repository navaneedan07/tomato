package com.tomato.dispatch.service;

import com.rabbitmq.client.Channel;
import com.tomato.config.RabbitMqConfig;
import com.tomato.dispatch.dto.DispatchMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class DispatchMessageListener {

    private static final Logger log = LoggerFactory.getLogger(DispatchMessageListener.class);

    private final DispatchEngineService dispatchEngineService;

    public DispatchMessageListener(DispatchEngineService dispatchEngineService) {
        this.dispatchEngineService = dispatchEngineService;
    }

    @RabbitListener(queues = RabbitMqConfig.DISPATCH_QUEUE, autoStartup = "${tomato.dispatch.worker-enabled:true}")
    public void onDispatchMessage(DispatchMessage message,
                                  Channel channel,
                                  @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            dispatchEngineService.dispatchOrder(message);
            channel.basicAck(deliveryTag, false);
        } catch (Exception ex) {
            log.error("Dispatch processing failed for order={}: {}", message.orderId(), ex.getMessage(), ex);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
