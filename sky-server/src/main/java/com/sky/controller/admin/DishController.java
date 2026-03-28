package com.sky.controller.admin;

import com.sky.constant.StatusConstant;
import com.sky.dto.DishDTO;
import com.sky.dto.DishPageQueryDTO;
import com.sky.entity.Dish;
import com.sky.result.PageResult;
import com.sky.result.Result;
import com.sky.service.CacheConsistencyService;
import com.sky.service.DishService;
import com.sky.vo.DishVO;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Slf4j
@RequestMapping("/admin/dish")
public class DishController {

    @Autowired
    private DishService dishService;
    @Autowired
    private CacheConsistencyService cacheConsistencyService;

    @PostMapping
    @ApiOperation(value = "Create dish")
    public Result add(@RequestBody DishDTO dishDTO) {
        log.info("create dish: {}", dishDTO);
        dishService.addWithFlaver(dishDTO);
        cacheConsistencyService.doubleDelete("dish_" + dishDTO.getCategoryId());
        return Result.success();
    }

    @GetMapping("/page")
    @ApiOperation(value = "Dish page query")
    public Result<PageResult> pageQuery(DishPageQueryDTO dishPageQueryDTO) {
        PageResult pageResult = dishService.pageQuery(dishPageQueryDTO);
        return Result.success(pageResult);
    }

    @DeleteMapping
    @ApiOperation(value = "Delete dish")
    public Result deleteDish(@RequestParam List<Long> ids) {
        log.info("delete dish ids: {}", ids);
        dishService.deleteDish(ids);
        cacheConsistencyService.doubleDeleteByPattern("dish_*");
        return Result.success();
    }

    @GetMapping("/{id}")
    @ApiOperation("Get dish by id")
    public Result<DishVO> queryDishById(@PathVariable("id") Long id) {
        DishVO dishVO = dishService.queryDishById(id);
        return Result.success(dishVO);
    }

    @PutMapping
    @ApiOperation("Update dish")
    public Result updateDish(@RequestBody DishDTO dishDTO) {
        dishService.updateDish(dishDTO);
        cacheConsistencyService.doubleDeleteByPattern("dish_*");
        return Result.success();
    }

    @PostMapping("/status/{status}")
    @ApiOperation("Enable or disable dish")
    public Result statusDish(@PathVariable("status") int status, long id) {
        long categoryId = dishService.statusDish(status, id);
        cacheConsistencyService.doubleDelete("dish_" + categoryId);
        return Result.success();
    }

    @GetMapping("/list")
    @ApiOperation("List dishes by category")
    public Result<List<Dish>> list(Long categoryId) {
        Dish dish = new Dish();
        dish.setCategoryId(categoryId);
        dish.setStatus(StatusConstant.ENABLE);
        return Result.success(dishService.list(dish));
    }
}
