package com.sky.service.impl;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.sky.context.BaseContext;
import com.sky.dto.OrdersCancelDTO;
import com.sky.dto.OrdersConfirmDTO;
import com.sky.dto.OrdersPageQueryDTO;
import com.sky.dto.OrdersPaymentDTO;
import com.sky.dto.OrdersRejectionDTO;
import com.sky.dto.OrdersSubmitDTO;
import com.sky.entity.AddressBook;
import com.sky.entity.OrderDetail;
import com.sky.entity.Orders;
import com.sky.entity.ShoppingCart;
import com.sky.entity.User;
import com.sky.exception.AddressBookBusinessException;
import com.sky.exception.OrderBusinessException;
import com.sky.exception.ShoppingCartBusinessException;
import com.sky.mapper.AddressBookMapper;
import com.sky.mapper.OrderDetailMapper;
import com.sky.mapper.OrderMapper;
import com.sky.mapper.ShoppingCartMapper;
import com.sky.mapper.UserMapper;
import com.sky.result.PageResult;
import com.sky.service.OrderService;
import com.sky.service.order.OrderEventProducer;
import com.sky.service.order.StockService;
import com.sky.utils.OrderShardRouter;
import com.sky.utils.SnowflakeIdWorker;
import com.sky.utils.WeChatPayUtil;
import com.sky.vo.OrderPaymentVO;
import com.sky.vo.OrderStatisticsVO;
import com.sky.vo.OrderSubmitVO;
import com.sky.vo.OrderVO;
import com.sky.websocket.WebSocketServer;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@Slf4j
public class OrderServiceImpl implements OrderService {

    private static final String IDEM_PREFIX = "order:submit:idem:";
    private static final String IDEM_RESULT_SUFFIX = ":result";
    private static final String PAY_SUCCESS_LOCK_PREFIX = "order:pay:success:";

    @Autowired
    private ShoppingCartMapper shoppingCartMapper;
    @Autowired
    private AddressBookMapper addressBookMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderDetailMapper orderDetailMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private WeChatPayUtil weChatPayUtil;
    @Autowired
    private WebSocketServer webSocketServer;
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    @Autowired
    private StockService stockService;
    @Autowired
    private OrderEventProducer orderEventProducer;
    @Autowired
    private SnowflakeIdWorker snowflakeIdWorker;
    @Autowired
    private OrderShardRouter orderShardRouter;

    @Override
    public OrderSubmitVO submit(OrdersSubmitDTO ordersSubmitDTO, String idempotencyKey) {
        Long userId = BaseContext.getCurrentId();

        List<ShoppingCart> shoppingCarts = shoppingCartMapper.queryById(userId);
        if (shoppingCarts == null || shoppingCarts.isEmpty()) {
            throw new ShoppingCartBusinessException("shopping cart is empty");
        }

        AddressBook addressBook = addressBookMapper.getById(ordersSubmitDTO.getAddressBookId());
        if (addressBook == null) {
            throw new AddressBookBusinessException("address is empty");
        }

        String idemRaw = (idempotencyKey == null || idempotencyKey.trim().isEmpty())
                ? JSON.toJSONString(ordersSubmitDTO)
                : idempotencyKey.trim();
        String idemKey = IDEM_PREFIX + userId + ":" + Integer.toHexString(idemRaw.hashCode());
        String resultKey = idemKey + IDEM_RESULT_SUFFIX;

        Boolean locked = redisTemplate.opsForValue().setIfAbsent(idemKey, "PROCESSING", 120, TimeUnit.SECONDS);
        if (Boolean.FALSE.equals(locked)) {
            Object cached = redisTemplate.opsForValue().get(resultKey);
            if (cached instanceof String) {
                return JSON.parseObject((String) cached, OrderSubmitVO.class);
            }
            throw new OrderBusinessException("duplicate submit, still processing");
        }

        List<StockService.StockDeductItem> deducted = new ArrayList<>();
        try {
            for (ShoppingCart cart : shoppingCarts) {
                String stockKey = stockService.buildStockKey(cart);
                if (!stockService.exists(stockKey)) {
                    continue;
                }
                if (!stockService.tryDeduct(stockKey, cart.getNumber())) {
                    stockService.rollback(deducted);
                    throw new OrderBusinessException("insufficient stock: " + cart.getName());
                }
                deducted.add(new StockService.StockDeductItem(stockKey, cart.getNumber()));
            }

            LocalDateTime now = LocalDateTime.now();
            String orderNumber = String.valueOf(snowflakeIdWorker.nextId());
            OrderSubmitVO vo = OrderSubmitVO.builder()
                    .id(null)
                    .orderNumber(orderNumber)
                    .orderAmount(ordersSubmitDTO.getAmount())
                    .orderTime(now)
                    .build();

            com.sky.dto.OrderCreateEvent event = new com.sky.dto.OrderCreateEvent();
            event.setOrderNumber(orderNumber);
            event.setUserId(userId);
            event.setOrderTime(now);
            event.setOrdersSubmitDTO(ordersSubmitDTO);
            event.setAddressBook(addressBook);
            event.setShoppingCarts(shoppingCarts);
            event.setDeductedStocks(deducted);
            event.setOrdersTable(orderShardRouter.ordersTable(now));
            event.setOrderDetailTable(orderShardRouter.orderDetailTable(now));
            orderEventProducer.sendCreateEvent(event);

            redisTemplate.opsForValue().set(resultKey, JSON.toJSONString(vo), 10, TimeUnit.MINUTES);
            redisTemplate.expire(idemKey, 10, TimeUnit.MINUTES);
            return vo;
        } catch (RuntimeException ex) {
            stockService.rollback(deducted);
            redisTemplate.delete(idemKey);
            throw ex;
        }
    }

    @Override
    public OrderPaymentVO payment(OrdersPaymentDTO ordersPaymentDTO) throws Exception {
        Long userId = BaseContext.getCurrentId();
        User user = userMapper.queryUserId(String.valueOf(userId));

        JSONObject jsonObject = weChatPayUtil.pay(
                ordersPaymentDTO.getOrderNumber(),
                new BigDecimal("0.01"),
                "Sky Takeout",
                user.getOpenid()
        );

        if ("ORDERPAID".equals(jsonObject.getString("code"))) {
            throw new OrderBusinessException("order already paid");
        }

        OrderPaymentVO vo = jsonObject.toJavaObject(OrderPaymentVO.class);
        vo.setPackageStr(jsonObject.getString("package"));
        return vo;
    }

    @Override
    public void paySuccess(String outTradeNo) {
        String lockKey = PAY_SUCCESS_LOCK_PREFIX + outTradeNo;
        Boolean first = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", 1, TimeUnit.DAYS);
        if (Boolean.FALSE.equals(first)) {
            return;
        }

        RoutedOrder routedOrder = findOrderByNumber(outTradeNo);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }

        Orders ordersDb = routedOrder.order;
        if (Orders.PAID.equals(ordersDb.getPayStatus()) || ordersDb.getStatus() >= Orders.TO_BE_CONFIRMED) {
            return;
        }

        int updated = orderMapper.updatePaySuccessIfPending(
                routedOrder.ordersTable,
                ordersDb.getId(),
                Orders.PENDING_PAYMENT,
                Orders.TO_BE_CONFIRMED,
                Orders.UN_PAID,
                Orders.PAID,
                LocalDateTime.now()
        );
        if (updated == 0) {
            return;
        }

        Map<String, Object> jsonMap = new HashMap<>();
        jsonMap.put("type", 1);
        jsonMap.put("orderId", ordersDb.getId());
        jsonMap.put("content", "order paid: " + outTradeNo);
        webSocketServer.sendToAllClient(JSON.toJSONString(jsonMap));
    }

    @Override
    public void remind(String id) {
        RoutedOrder routedOrder = null;
        try {
            routedOrder = findOrderById(Long.valueOf(id));
        } catch (Exception ignore) {
            // fallback to order number
        }
        if (routedOrder == null) {
            routedOrder = findOrderByNumber(id);
        }
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }

        Map<String, Object> jsonMap = new HashMap<>();
        jsonMap.put("type", 2);
        jsonMap.put("orderId", routedOrder.order.getId());
        jsonMap.put("content", "order reminder: " + routedOrder.order.getNumber());
        webSocketServer.sendToAllClient(JSON.toJSONString(jsonMap));
    }

    @Override
    public PageResult conditionSearch(OrdersPageQueryDTO ordersPageQueryDTO) {
        PageHelper.startPage(ordersPageQueryDTO.getPage(), ordersPageQueryDTO.getPageSize());
        Page<Orders> page = orderMapper.pageQuery(ordersPageQueryDTO);
        List<OrderVO> records = page.getResult().stream().map(this::toOrderVO).collect(Collectors.toList());
        return new PageResult(page.getTotal(), records);
    }

    @Override
    public OrderVO details(Long id) {
        RoutedOrder routedOrder = findOrderById(id);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        return toOrderVO(routedOrder.order);
    }

    @Override
    @Transactional
    public void confirm(OrdersConfirmDTO ordersConfirmDTO) {
        RoutedOrder routedOrder = findOrderById(ordersConfirmDTO.getId());
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }

        if (!Orders.TO_BE_CONFIRMED.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.CONFIRMED);
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    @Transactional
    public void rejection(OrdersRejectionDTO ordersRejectionDTO) {
        RoutedOrder routedOrder = findOrderById(ordersRejectionDTO.getId());
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (!Orders.TO_BE_CONFIRMED.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.CANCELLED);
        update.setRejectionReason(ordersRejectionDTO.getRejectionReason());
        update.setCancelReason(ordersRejectionDTO.getRejectionReason());
        update.setCancelTime(LocalDateTime.now());
        if (Orders.PAID.equals(routedOrder.order.getPayStatus())) {
            update.setPayStatus(Orders.REFUND);
        }
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    @Transactional
    public void cancel(OrdersCancelDTO ordersCancelDTO) {
        RoutedOrder routedOrder = findOrderById(ordersCancelDTO.getId());
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (Orders.COMPLETED.equals(routedOrder.order.getStatus()) || Orders.CANCELLED.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.CANCELLED);
        update.setCancelReason(StringUtils.isBlank(ordersCancelDTO.getCancelReason()) ? "admin cancel order" : ordersCancelDTO.getCancelReason());
        update.setCancelTime(LocalDateTime.now());
        if (Orders.PAID.equals(routedOrder.order.getPayStatus())) {
            update.setPayStatus(Orders.REFUND);
        }
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    @Transactional
    public void delivery(Long id) {
        RoutedOrder routedOrder = findOrderById(id);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (!Orders.CONFIRMED.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.DELIVERY_IN_PROGRESS);
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    @Transactional
    public void complete(Long id) {
        RoutedOrder routedOrder = findOrderById(id);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (!Orders.DELIVERY_IN_PROGRESS.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.COMPLETED);
        update.setDeliveryTime(LocalDateTime.now());
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    public OrderStatisticsVO statistics() {
        OrderStatisticsVO vo = new OrderStatisticsVO();
        vo.setToBeConfirmed(valueOrZero(orderMapper.countByStatus(Orders.TO_BE_CONFIRMED)));
        vo.setConfirmed(valueOrZero(orderMapper.countByStatus(Orders.CONFIRMED)));
        vo.setDeliveryInProgress(valueOrZero(orderMapper.countByStatus(Orders.DELIVERY_IN_PROGRESS)));
        return vo;
    }

    @Override
    public PageResult historyOrders(OrdersPageQueryDTO ordersPageQueryDTO) {
        ordersPageQueryDTO.setUserId(BaseContext.getCurrentId());
        PageHelper.startPage(ordersPageQueryDTO.getPage(), ordersPageQueryDTO.getPageSize());
        Page<Orders> page = orderMapper.pageQuery(ordersPageQueryDTO);
        List<OrderVO> records = page.getResult().stream().map(this::toOrderVO).collect(Collectors.toList());
        return new PageResult(page.getTotal(), records);
    }

    @Override
    @Transactional
    public void userCancelById(Long id) {
        RoutedOrder routedOrder = findOrderById(id);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (!BaseContext.getCurrentId().equals(routedOrder.order.getUserId())) {
            throw new OrderBusinessException("order not found");
        }
        if (Orders.COMPLETED.equals(routedOrder.order.getStatus()) || Orders.CANCELLED.equals(routedOrder.order.getStatus())) {
            throw new OrderBusinessException("order status error");
        }

        Orders update = new Orders();
        update.setId(routedOrder.order.getId());
        update.setStatus(Orders.CANCELLED);
        update.setCancelReason("user cancel order");
        update.setCancelTime(LocalDateTime.now());
        if (Orders.PAID.equals(routedOrder.order.getPayStatus())) {
            update.setPayStatus(Orders.REFUND);
        }
        orderMapper.updateToTable(routedOrder.ordersTable, update);
    }

    @Override
    @Transactional
    public void repetition(Long id) {
        RoutedOrder routedOrder = findOrderById(id);
        if (routedOrder == null) {
            throw new OrderBusinessException("order not found");
        }
        if (!BaseContext.getCurrentId().equals(routedOrder.order.getUserId())) {
            throw new OrderBusinessException("order not found");
        }

        List<OrderDetail> details = getOrderDetailList(routedOrder.order);
        Long userId = BaseContext.getCurrentId();
        LocalDateTime now = LocalDateTime.now();
        for (OrderDetail detail : details) {
            ShoppingCart shoppingCart = new ShoppingCart();
            shoppingCart.setName(detail.getName());
            shoppingCart.setImage(detail.getImage());
            shoppingCart.setUserId(userId);
            shoppingCart.setDishId(detail.getDishId());
            shoppingCart.setSetmealId(detail.getSetmealId());
            shoppingCart.setDishFlavor(detail.getDishFlavor());
            shoppingCart.setNumber(detail.getNumber());
            shoppingCart.setAmount(detail.getAmount());
            shoppingCart.setCreateTime(now);
            shoppingCartMapper.insert(shoppingCart);
        }
    }

    private OrderVO toOrderVO(Orders order) {
        OrderVO orderVO = new OrderVO();
        BeanUtils.copyProperties(order, orderVO);
        List<OrderDetail> details = getOrderDetailList(order);
        orderVO.setOrderDetailList(details);
        orderVO.setOrderDishes(buildOrderDishes(details));
        return orderVO;
    }

    private List<OrderDetail> getOrderDetailList(Orders order) {
        LocalDateTime orderTime = order.getOrderTime() == null ? LocalDateTime.now() : order.getOrderTime();
        String detailTable = orderShardRouter.orderDetailTable(orderTime);
        try {
            return orderDetailMapper.getByOrderIdFromTable(detailTable, order.getId());
        } catch (Exception ex) {
            log.debug("query order detail from table failed, fallback default table, table={}", detailTable);
            return orderDetailMapper.getByOrderId(order.getId());
        }
    }

    private String buildOrderDishes(List<OrderDetail> details) {
        if (details == null || details.isEmpty()) {
            return "";
        }
        List<String> items = new ArrayList<>();
        for (OrderDetail detail : details) {
            items.add(detail.getName() + "*" + detail.getNumber());
        }
        return StringUtils.join(items, ";");
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private RoutedOrder findOrderByNumber(String orderNumber) {
        for (String table : orderShardRouter.candidateOrdersTables(LocalDateTime.now())) {
            try {
                Orders orders = orderMapper.getByNumberFromTable(table, orderNumber);
                if (orders != null) {
                    return new RoutedOrder(table, orders);
                }
            } catch (Exception ex) {
                log.debug("query order by number failed in table: {}", table);
            }
        }
        return null;
    }

    private RoutedOrder findOrderById(Long id) {
        for (String table : orderShardRouter.candidateOrdersTables(LocalDateTime.now())) {
            try {
                Orders orders = orderMapper.getByIdFromTable(table, id);
                if (orders != null) {
                    return new RoutedOrder(table, orders);
                }
            } catch (Exception ex) {
                log.debug("query order by id failed in table: {}", table);
            }
        }
        return null;
    }

    private static class RoutedOrder {
        private final String ordersTable;
        private final Orders order;

        private RoutedOrder(String ordersTable, Orders order) {
            this.ordersTable = ordersTable;
            this.order = order;
        }
    }
}
