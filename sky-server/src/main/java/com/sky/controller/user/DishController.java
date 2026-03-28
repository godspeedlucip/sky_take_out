package com.sky.controller.user;

import com.sky.constant.StatusConstant;
import com.sky.entity.Dish;
import com.sky.result.Result;
import com.sky.service.DishService;
import com.sky.vo.DishVO;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController("userDishController")
@RequestMapping("/user/dish")
@Slf4j
@Api(tags = "C端-菜品浏览接口")
public class DishController {
    @Autowired
    private DishService dishService;

    @Autowired
    private RedisTemplate redisTemplate;

    /**
     * 根据分类id查询菜品
     *
     * @param categoryId
     * @return
     */
    @GetMapping("/list")
    @ApiOperation("根据分类id查询菜品")
    public Result<List<DishVO>> list(Long categoryId) {
        // 首先从redis中去尝试读取
        String query_key = "dish_"+categoryId;

        // 将得到的string类型转为目标的Lidst<DishVO>
        List<DishVO> list = (List<DishVO>) redisTemplate.opsForValue().get(query_key);

        // 检查是否查到了
        if(list != null  && list.size()>0){
            log.info("redis 已经查到数据了");
            return Result.success(list);
        }

        // 要是没有查到
        Dish dish = new Dish();
        dish.setCategoryId(categoryId);
        dish.setStatus(StatusConstant.ENABLE);//查询起售中的菜品
        list = dishService.listWithFlavor(dish);

        // 将sql查询到的结果放入redis
        redisTemplate.opsForValue().set(query_key, list);

        return Result.success(list);
    }
}
//
//package com.sky.controller.user;
//
//import com.sky.constant.StatusConstant;
//import com.sky.entity.Dish;
//import com.sky.result.Result;
//import com.sky.service.DishService;
//import com.sky.vo.DishVO;
//import io.swagger.annotations.Api;
//import io.swagger.annotations.ApiOperation;
//import lombok.extern.slf4j.Slf4j;
//import org.redisson.api.RLock;
//import org.redisson.api.RedissonClient;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.data.redis.core.RedisTemplate;
//import org.springframework.web.bind.annotation.GetMapping;
//import org.springframework.web.bind.annotation.RequestMapping;
//import org.springframework.web.bind.annotation.RestController;
//
//import java.util.ArrayList;
//import java.util.List;
//import java.util.Random;
//import java.util.concurrent.TimeUnit;
//
//@RestController("userDishController")
//@RequestMapping("/user/dish")
//@Slf4j
//@Api(tags = "C端-菜品浏览接口")
//public class DishController {
//    @Autowired
//    private DishService dishService;
//
//    @Autowired
//    private RedisTemplate redisTemplate;
//
//    // 引入 Redisson 客户端
//    @Autowired
//    private RedissonClient redissonClient;
//
//    @GetMapping("/list")
//    @ApiOperation("根据分类id查询菜品")
//    public Result<List<DishVO>> list(Long categoryId) {
//        String query_key = "dish_" + categoryId;
//
//        // 1. 先查缓存
//        List<DishVO> list = (List<DishVO>) redisTemplate.opsForValue().get(query_key);
//
//        // 【防穿透】：只要查出来不为 null（哪怕是空集合），就直接返回
//        // 注意：原代码是 list != null && list.size() > 0，这里必须去掉 size > 0 的判断，才能拦截空集合
//        if (list != null) {
//            // 假如查不到就会返回Null。在后面查不到数据库中的数据时才会不为null但是为size为0
//            log.info("redis 已经查到数据了，命中缓存");
//            return Result.success(list);
//        }
//
//        // 2. 【防击穿】：缓存未命中，使用 Redisson 分布式锁防击穿
//        String lockKey = "lock:dish:" + categoryId; //只有相同分类的查询会竞争同一把锁
//        RLock lock = redissonClient.getLock(lockKey);
//
//        try {
//            // 尝试获取锁：最多等待 10 秒，上锁后 30 秒自动解锁防死锁
//            boolean isLock = lock.tryLock(10, 30, TimeUnit.SECONDS);
//            /**
//             *                     Wait Time (10s)：线程如果没拿到锁，最多等 10 秒。超过 10 秒还没拿到就返回 false。这防止了线程在极端情况下无限阻塞。
//             *                     Lease Time (30s)：拿到锁后，如果程序崩溃没手动释放，锁会在 30 秒后自动过期。这是防止死锁的关键保险。
//             */
//
//            if (isLock) {
//                try {
//                    // Double Check (双重检查锁)：拿到锁后，再查一次 Redis，防止其他线程刚好重建完缓存
//                    // 线程 A 抢到了锁，去查数据库。此时线程 B 在等待锁。当线程 A 查完数据库并更新了缓存，释放锁后，线程 B 紧接着拿到了锁。如果没有 Double Check：线程 B 会再次查询数据库，造成资源浪费。
//                    list = (List<DishVO>) redisTemplate.opsForValue().get(query_key);
//                    if (list != null) {
//                        return Result.success(list);
//                    }
//
//                    // 真正去查数据库
//                    Dish dish = new Dish();
//                    dish.setCategoryId(categoryId);
//                    dish.setStatus(StatusConstant.ENABLE);
//                    list = dishService.listWithFlavor(dish);
//
//                    // 3. 【防穿透 & 防雪崩】：数据写入缓存
//                    if (list == null || list.isEmpty()) {
//                        // 【防穿透】：数据库查不到，存入空集合，并设置较短的过期时间（例如 5 分钟）
//                        redisTemplate.opsForValue().set(query_key, new ArrayList<>(), 5, TimeUnit.MINUTES);
//                    } else {
//                        // 【防雪崩】：基础过期时间 + 随机波动时间（例如 1 小时 + 0~30 分钟随机）
//                        int randomMinutes = new Random().nextInt(30);
//                        redisTemplate.opsForValue().set(query_key, list, 60 + randomMinutes, TimeUnit.MINUTES);
//                    }
//
//                    return Result.success(list);
//
//                } finally {
//                    // 业务执行完毕，释放当前线程持有的锁
//                    if (lock.isHeldByCurrentThread()) {
//                        lock.unlock();
//                    }
//                }
//            } else {
//                // 没有获取到锁，说明有其他线程正在查数据库重建缓存
//                // 稍微休眠一下再重试（自旋/递归）
//                Thread.sleep(100);
//                return list(categoryId);
//            }
//        } catch (InterruptedException e) {
//            log.error("获取分布式锁失败，系统异常", e);
//            return Result.error("系统繁忙，请稍后再试");
//        }
//    }
//}
