package com.sky.mapper;

import com.sky.entity.OrderDetail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderDetailMapper {

    void insertBatch(List<OrderDetail> orderDetails);

    void insertBatchToTable(@Param("orderDetailTable") String orderDetailTable,
                            @Param("orderDetails") List<OrderDetail> orderDetails);

    List<OrderDetail> getByOrderId(Long orderId);

    List<OrderDetail> getByOrderIdFromTable(@Param("orderDetailTable") String orderDetailTable,
                                            @Param("orderId") Long orderId);
}
