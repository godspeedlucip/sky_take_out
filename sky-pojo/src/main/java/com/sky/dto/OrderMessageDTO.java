package com.sky.dto;

import com.sky.entity.AddressBook;
import com.sky.entity.ShoppingCart;
import lombok.Data;
import java.io.Serializable;
import java.util.List;

/**
 * 异步下单 MQ 传输对象
 */
@Data
public class OrderMessageDTO implements Serializable {
    private Long userId;
    private OrdersSubmitDTO ordersSubmitDTO;
    private List<ShoppingCart> shoppingCarts;
    private AddressBook addressBook;
    private String orderNumber; // 预先生成的订单号
}
