package com.sky.task;

import com.sky.entity.Orders;
import com.sky.mapper.OrderMapper;
import com.sky.utils.OrderShardRouter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Slf4j
public class OrderTask {

    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderShardRouter orderShardRouter;

    @Scheduled(cron = "0 * * * * ?")
    public void deleteOrder() {
        LocalDateTime overTime = LocalDateTime.now().minusMinutes(15);
        for (String table : orderShardRouter.candidateOrdersTables(LocalDateTime.now())) {
            List<Orders> timedOut = orderMapper.getByStatusAndOrdertimeFromTable(table, Orders.PENDING_PAYMENT, overTime);
            for (Orders order : timedOut) {
                order.setStatus(Orders.CANCELLED);
                order.setCancelReason("timeout unpaid");
                order.setCancelTime(LocalDateTime.now());
                orderMapper.updateToTable(table, order);
            }
        }
    }

    @Scheduled(cron = "0 0 1 * * ?")
    public void completeOrder() {
        LocalDateTime overTime = LocalDateTime.now().minusMinutes(60);
        for (String table : orderShardRouter.candidateOrdersTables(LocalDateTime.now())) {
            List<Orders> inDelivery = orderMapper.getByStatusAndOrdertimeFromTable(table, Orders.DELIVERY_IN_PROGRESS, overTime);
            for (Orders order : inDelivery) {
                order.setStatus(Orders.COMPLETED);
                order.setDeliveryTime(LocalDateTime.now());
                orderMapper.updateToTable(table, order);
            }
        }
    }
}
