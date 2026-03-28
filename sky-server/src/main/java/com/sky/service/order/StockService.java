package com.sky.service.order;

import com.sky.entity.ShoppingCart;

import java.io.Serializable;
import java.util.List;

public interface StockService {

    boolean exists(String stockKey);

    boolean tryDeduct(String stockKey, Integer quantity);

    void increase(String stockKey, Integer quantity);

    void rollback(List<StockDeductItem> deducted);

    String buildStockKey(ShoppingCart cart);

    class StockDeductItem implements Serializable {
        private String stockKey;
        private Integer quantity;

        public StockDeductItem() {
        }

        public StockDeductItem(String stockKey, Integer quantity) {
            this.stockKey = stockKey;
            this.quantity = quantity;
        }

        public String getStockKey() {
            return stockKey;
        }

        public Integer getQuantity() {
            return quantity;
        }

        public void setStockKey(String stockKey) {
            this.stockKey = stockKey;
        }

        public void setQuantity(Integer quantity) {
            this.quantity = quantity;
        }
    }
}
