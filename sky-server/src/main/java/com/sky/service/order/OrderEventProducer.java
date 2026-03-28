package com.sky.service.order;

import com.sky.config.mq.RabbitOrderConfig;
import com.sky.dto.OrderCreateEvent;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class OrderEventProducer {

    @Autowired
    private RabbitTemplate rabbitTemplate;

    public void sendCreateEvent(OrderCreateEvent event) {
        rabbitTemplate.convertAndSend(
                RabbitOrderConfig.ORDER_EXCHANGE,
                RabbitOrderConfig.ORDER_CREATE_ROUTING_KEY,
                event
        );
    }
}
