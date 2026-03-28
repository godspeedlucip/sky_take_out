package com.sky.service.order;

import com.sky.entity.ShoppingCart;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

@Service
public class RedisLuaStockService implements StockService {

    private static final String STOCK_DEDUCT_SCRIPT =
            "local stock = redis.call('get', KEYS[1]);" +
            "if (not stock) then return -1 end;" +
            "stock = tonumber(stock);" +
            "local qty = tonumber(ARGV[1]);" +
            "if (stock < qty) then return 0 end;" +
            "redis.call('decrby', KEYS[1], qty);" +
            "return 1;";

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Override
    public boolean exists(String stockKey) {
        Boolean exists = redisTemplate.hasKey(stockKey);
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public boolean tryDeduct(String stockKey, Integer quantity) {
        DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>();
        redisScript.setScriptText(STOCK_DEDUCT_SCRIPT);
        redisScript.setResultType(Long.class);
        Long result = redisTemplate.execute(redisScript, Collections.singletonList(stockKey), quantity);
        return result != null && result == 1L;
    }

    @Override
    public void increase(String stockKey, Integer quantity) {
        redisTemplate.opsForValue().increment(stockKey, quantity);
    }

    @Override
    public void rollback(List<StockDeductItem> deducted) {
        if (deducted == null) {
            return;
        }
        for (StockDeductItem item : deducted) {
            increase(item.getStockKey(), item.getQuantity());
        }
    }

    @Override
    public String buildStockKey(ShoppingCart cart) {
        if (cart.getDishId() != null) {
            return "stock:dish:" + cart.getDishId();
        }
        if (cart.getSetmealId() != null) {
            return "stock:setmeal:" + cart.getSetmealId();
        }
        throw new IllegalArgumentException("shopping cart item has no sku id");
    }
}
