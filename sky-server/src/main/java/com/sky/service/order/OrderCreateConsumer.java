package com.sky.service.order;

import com.sky.config.mq.RabbitOrderConfig;
import com.sky.dto.OrderCreateEvent;
import com.sky.entity.OrderDetail;
import com.sky.entity.Orders;
import com.sky.entity.ShoppingCart;
import com.sky.mapper.OrderDetailMapper;
import com.sky.mapper.OrderMapper;
import com.sky.mapper.ShoppingCartMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
public class OrderCreateConsumer {

    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderDetailMapper orderDetailMapper;
    @Autowired
    private ShoppingCartMapper shoppingCartMapper;
    @Autowired
    private StockService stockService;

    @RabbitListener(queues = RabbitOrderConfig.ORDER_CREATE_QUEUE)
    @Transactional
    public void consume(OrderCreateEvent event) {
        if (orderMapper.getByNumberFromTable(event.getOrdersTable(), event.getOrderNumber()) != null) {
            return;
        }

        try {
            Orders order = new Orders();
            BeanUtils.copyProperties(event.getOrdersSubmitDTO(), order);
            order.setNumber(event.getOrderNumber());
            order.setOrderTime(event.getOrderTime());
            order.setUserId(event.getUserId());
            order.setStatus(Orders.PENDING_PAYMENT);
            order.setPayStatus(Orders.UN_PAID);
            order.setPhone(event.getAddressBook().getPhone());
            order.setAddress(event.getAddressBook().getDetail());
            order.setConsignee(event.getAddressBook().getConsignee());

            orderMapper.insertToTable(event.getOrdersTable(), order);
            Orders persistedOrder = orderMapper.getByNumberFromTable(event.getOrdersTable(), event.getOrderNumber());
            if (persistedOrder == null) {
                throw new IllegalStateException("order create failed, cannot reload inserted order");
            }

            List<OrderDetail> orderDetails = new ArrayList<>();
            for (ShoppingCart cart : event.getShoppingCarts()) {
                OrderDetail orderDetail = new OrderDetail();
                BeanUtils.copyProperties(cart, orderDetail);
                orderDetail.setOrderId(persistedOrder.getId());
                orderDetails.add(orderDetail);
            }
            orderDetailMapper.insertBatchToTable(event.getOrderDetailTable(), orderDetails);
            shoppingCartMapper.clearById(event.getUserId());
        } catch (Exception ex) {
            stockService.rollback(event.getDeductedStocks());
            log.error("consume order create event failed, orderNumber={}", event.getOrderNumber(), ex);
            throw ex;
        }
    }
}
