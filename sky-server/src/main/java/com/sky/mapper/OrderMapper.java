package com.sky.mapper;

import com.github.pagehelper.Page;
import com.sky.dto.GoodsSalesDTO;
import com.sky.dto.OrdersPageQueryDTO;
import com.sky.entity.Orders;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMapper {

    long insert(Orders order);

    long insertToTable(@Param("ordersTable") String ordersTable, @Param("order") Orders order);

    @Select("select * from orders where number = #{orderNumber}")
    Orders getByNumber(String orderNumber);

    Orders getByNumberFromTable(@Param("ordersTable") String ordersTable, @Param("orderNumber") String orderNumber);

    @Select("select * from orders where id = #{id}")
    Orders getById(Long id);

    Orders getByIdFromTable(@Param("ordersTable") String ordersTable, @Param("id") Long id);

    void update(Orders orders);

    void updateToTable(@Param("ordersTable") String ordersTable, @Param("orders") Orders orders);

    @Select("select * from orders where status=#{status} and order_time < #{overTime}")
    List<Orders> getByStatusAndOrdertimeGT(long status, LocalDateTime overTime);

    List<Orders> getByStatusAndOrdertimeFromTable(@Param("ordersTable") String ordersTable,
                                                  @Param("status") long status,
                                                  @Param("overTime") LocalDateTime overTime);

    Double getCountByTime(LocalDateTime begin, LocalDateTime end, Integer status);

    Integer countByStatus(Integer status);

    Integer countByStatusAndTime(@Param("begin") LocalDateTime begin,
                                 @Param("end") LocalDateTime end,
                                 @Param("status") Integer status);

    Page<Orders> pageQuery(OrdersPageQueryDTO ordersPageQueryDTO);

    List<GoodsSalesDTO> getTop10Dish(LocalDateTime begin, LocalDateTime end, Integer status);

    int updatePaySuccessIfPending(@Param("ordersTable") String ordersTable,
                                  @Param("id") Long id,
                                  @Param("fromStatus") Integer fromStatus,
                                  @Param("toStatus") Integer toStatus,
                                  @Param("fromPayStatus") Integer fromPayStatus,
                                  @Param("toPayStatus") Integer toPayStatus,
                                  @Param("checkoutTime") LocalDateTime checkoutTime);
}
