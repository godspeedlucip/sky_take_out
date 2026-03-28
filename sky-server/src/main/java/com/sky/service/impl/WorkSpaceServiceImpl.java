package com.sky.service.impl;

import com.sky.constant.StatusConstant;
import com.sky.entity.Orders;
import com.sky.mapper.DishMapper;
import com.sky.mapper.OrderMapper;
import com.sky.mapper.ReportMapper;
import com.sky.mapper.SetmealMapper;
import com.sky.mapper.UserMapper;
import com.sky.service.WorkSpaceService;
import com.sky.vo.BusinessDataVO;
import com.sky.vo.DishOverViewVO;
import com.sky.vo.OrderOverViewVO;
import com.sky.vo.SetmealOverViewVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
public class WorkSpaceServiceImpl implements WorkSpaceService {

    @Autowired
    private ReportMapper reportMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private DishMapper dishMapper;
    @Autowired
    private SetmealMapper setmealMapper;

    @Override
    public BusinessDataVO getBusinessData(LocalDateTime begin, LocalDateTime end) {
        Double turnover = reportMapper.getByStatusAndTime(begin, end, Orders.COMPLETED);
        Integer validOrderCount = orderMapper.countByStatusAndTime(begin, end, Orders.COMPLETED);
        Integer totalOrderCount = orderMapper.countByStatusAndTime(begin, end, null);
        Double newUsers = userMapper.getCountByTime(begin, end);

        double turnoverValue = turnover == null ? 0D : turnover;
        int validCount = validOrderCount == null ? 0 : validOrderCount;
        int totalCount = totalOrderCount == null ? 0 : totalOrderCount;
        int newUserCount = newUsers == null ? 0 : newUsers.intValue();

        double orderCompletionRate = totalCount == 0 ? 0D : (double) validCount / totalCount;
        double unitPrice = validCount == 0 ? 0D : turnoverValue / validCount;

        return BusinessDataVO.builder()
                .turnover(turnoverValue)
                .validOrderCount(validCount)
                .orderCompletionRate(orderCompletionRate)
                .unitPrice(unitPrice)
                .newUsers(newUserCount)
                .build();
    }

    @Override
    public OrderOverViewVO getOrderOverView() {
        int waitingOrders = valueOrZero(orderMapper.countByStatus(Orders.TO_BE_CONFIRMED));
        int deliveredOrders = valueOrZero(orderMapper.countByStatus(Orders.CONFIRMED));
        int completedOrders = valueOrZero(orderMapper.countByStatus(Orders.COMPLETED));
        int cancelledOrders = valueOrZero(orderMapper.countByStatus(Orders.CANCELLED));

        return OrderOverViewVO.builder()
                .waitingOrders(waitingOrders)
                .deliveredOrders(deliveredOrders)
                .completedOrders(completedOrders)
                .cancelledOrders(cancelledOrders)
                .allOrders(waitingOrders + deliveredOrders + completedOrders + cancelledOrders)
                .build();
    }

    @Override
    public DishOverViewVO getDishOverView() {
        return DishOverViewVO.builder()
                .sold(valueOrZero(dishMapper.countByStatus(StatusConstant.ENABLE)))
                .discontinued(valueOrZero(dishMapper.countByStatus(StatusConstant.DISABLE)))
                .build();
    }

    @Override
    public SetmealOverViewVO getSetmealOverView() {
        return SetmealOverViewVO.builder()
                .sold(valueOrZero(setmealMapper.countByStatus(StatusConstant.ENABLE)))
                .discontinued(valueOrZero(setmealMapper.countByStatus(StatusConstant.DISABLE)))
                .build();
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }
}
