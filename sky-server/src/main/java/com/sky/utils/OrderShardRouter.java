package com.sky.utils;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Component
public class OrderShardRouter {

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    @Value("${sky.sharding.enabled:false}")
    private boolean shardingEnabled;

    @Value("${sky.sharding.scan-months:2}")
    private int scanMonths;

    public String ordersTable(LocalDateTime time) {
        if (!shardingEnabled) {
            return "orders";
        }
        return "orders_" + MONTH_FORMATTER.format(time);
    }

    public String orderDetailTable(LocalDateTime time) {
        if (!shardingEnabled) {
            return "order_detail";
        }
        return "order_detail_" + MONTH_FORMATTER.format(time);
    }

    public List<String> candidateOrdersTables(LocalDateTime anchor) {
        List<String> tables = new ArrayList<>();
        if (!shardingEnabled) {
            tables.add("orders");
            return tables;
        }

        int months = Math.max(scanMonths, 1);
        for (int i = 0; i < months; i++) {
            tables.add("orders_" + MONTH_FORMATTER.format(anchor.minusMonths(i)));
        }
        return tables;
    }
}
