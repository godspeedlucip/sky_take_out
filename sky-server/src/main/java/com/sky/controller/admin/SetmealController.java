package com.sky.controller.admin;

import com.sky.dto.SetmealDTO;
import com.sky.dto.SetmealPageQueryDTO;
import com.sky.result.PageResult;
import com.sky.result.Result;
import com.sky.service.CacheConsistencyService;
import com.sky.service.SetmealService;
import com.sky.vo.SetmealVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/setmeal")
@Api(tags = "Setmeal APIs")
@Slf4j
public class SetmealController {

    @Autowired
    private SetmealService setmealService;
    @Autowired
    private CacheConsistencyService cacheConsistencyService;

    @PostMapping
    @ApiOperation("Create setmeal")
    public Result save(@RequestBody SetmealDTO setmealDTO) {
        setmealService.saveWithDish(setmealDTO);
        cacheConsistencyService.doubleDeleteByPattern("setmealCache::*");
        return Result.success();
    }

    @GetMapping("/page")
    @ApiOperation("Page query")
    public Result<PageResult> page(SetmealPageQueryDTO queryDTO) {
        return Result.success(setmealService.pageQuery(queryDTO));
    }

    @DeleteMapping
    @ApiOperation("Delete batch")
    public Result delete(@RequestParam List<Long> ids) {
        setmealService.deleteBatch(ids);
        cacheConsistencyService.doubleDeleteByPattern("setmealCache::*");
        return Result.success();
    }

    @GetMapping("/{id}")
    @ApiOperation("Get by id")
    public Result<SetmealVO> getById(@PathVariable Long id) {
        return Result.success(setmealService.getByIdWithDish(id));
    }

    @PutMapping
    @ApiOperation("Update setmeal")
    public Result update(@RequestBody SetmealDTO setmealDTO) {
        setmealService.update(setmealDTO);
        cacheConsistencyService.doubleDeleteByPattern("setmealCache::*");
        return Result.success();
    }

    @PostMapping("/status/{status}")
    @ApiOperation("Enable or disable")
    public Result startOrStop(@PathVariable Integer status, Long id) {
        setmealService.startOrStop(status, id);
        cacheConsistencyService.doubleDeleteByPattern("setmealCache::*");
        return Result.success();
    }
}
