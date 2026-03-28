package com.sky.controller.admin;

import com.sky.result.Result;
import com.sky.service.WorkSpaceService;
import com.sky.vo.BusinessDataVO;
import com.sky.vo.DishOverViewVO;
import com.sky.vo.OrderOverViewVO;
import com.sky.vo.SetmealOverViewVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@RestController
@RequestMapping("/admin/workspace")
@Api(tags = "Workspace APIs")
@Slf4j
public class WorkspaceController {

    @Autowired
    private WorkSpaceService workSpaceService;

    @GetMapping("/businessData")
    @ApiOperation("Business data")
    public Result<BusinessDataVO> businessData(
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate begin,
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate end) {
        LocalDate beginDate = begin == null ? LocalDate.now() : begin;
        LocalDate endDate = end == null ? beginDate : end;
        LocalDateTime beginTime = LocalDateTime.of(beginDate, LocalTime.MIN);
        LocalDateTime endTime = LocalDateTime.of(endDate, LocalTime.MAX);
        return Result.success(workSpaceService.getBusinessData(beginTime, endTime));
    }

    @GetMapping("/overviewOrders")
    @ApiOperation("Order overview")
    public Result<OrderOverViewVO> overviewOrders() {
        return Result.success(workSpaceService.getOrderOverView());
    }

    @GetMapping("/overviewDishes")
    @ApiOperation("Dish overview")
    public Result<DishOverViewVO> overviewDishes() {
        return Result.success(workSpaceService.getDishOverView());
    }

    @GetMapping("/overviewSetmeals")
    @ApiOperation("Setmeal overview")
    public Result<SetmealOverViewVO> overviewSetmeals() {
        return Result.success(workSpaceService.getSetmealOverView());
    }
}
