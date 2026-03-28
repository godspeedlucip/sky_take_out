package com.sky.dto;

import com.sky.entity.AddressBook;
import com.sky.entity.ShoppingCart;
import com.sky.service.order.StockService;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

public class OrderCreateEvent implements Serializable {
    private String orderNumber;
    private Long userId;
    private LocalDateTime orderTime;
    private com.sky.dto.OrdersSubmitDTO ordersSubmitDTO;
    private AddressBook addressBook;
    private List<ShoppingCart> shoppingCarts;
    private List<StockService.StockDeductItem> deductedStocks;
    private String ordersTable;
    private String orderDetailTable;

    public String getOrderNumber() { return orderNumber; }
    public void setOrderNumber(String orderNumber) { this.orderNumber = orderNumber; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public LocalDateTime getOrderTime() { return orderTime; }
    public void setOrderTime(LocalDateTime orderTime) { this.orderTime = orderTime; }
    public com.sky.dto.OrdersSubmitDTO getOrdersSubmitDTO() { return ordersSubmitDTO; }
    public void setOrdersSubmitDTO(com.sky.dto.OrdersSubmitDTO ordersSubmitDTO) { this.ordersSubmitDTO = ordersSubmitDTO; }
    public AddressBook getAddressBook() { return addressBook; }
    public void setAddressBook(AddressBook addressBook) { this.addressBook = addressBook; }
    public List<ShoppingCart> getShoppingCarts() { return shoppingCarts; }
    public void setShoppingCarts(List<ShoppingCart> shoppingCarts) { this.shoppingCarts = shoppingCarts; }
    public List<StockService.StockDeductItem> getDeductedStocks() { return deductedStocks; }
    public void setDeductedStocks(List<StockService.StockDeductItem> deductedStocks) { this.deductedStocks = deductedStocks; }
    public String getOrdersTable() { return ordersTable; }
    public void setOrdersTable(String ordersTable) { this.ordersTable = ordersTable; }
    public String getOrderDetailTable() { return orderDetailTable; }
    public void setOrderDetailTable(String orderDetailTable) { this.orderDetailTable = orderDetailTable; }
}
