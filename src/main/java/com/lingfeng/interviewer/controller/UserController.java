package com.lingfeng.interviewer.controller;

import com.lingfeng.interviewer.common.RateLimit;
import com.lingfeng.interviewer.common.Result;
import com.lingfeng.interviewer.dto.LoginRequest;
import com.lingfeng.interviewer.dto.RegisterRequest;
import com.lingfeng.interviewer.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 登录 / 注册入口。
 *
 * 【教学笔记 · 为什么这两个接口不需要登录】
 * 登录时用户还没有 token，如果被 SaInterceptor 拦住就永远登不进去（死锁）。
 * 注意本项目拦截器是“白名单”写法（只拦 /interview、/resume、/rag），
 * 所以 /user/** 天然放行——不是因为 exclude 配了它。
 *
 * 【登录限流】
 * @RateLimit(key="login", window=60, limit=5)：同一 IP 一分钟最多 5 次，防暴力破解。
 */
@RestController
@RequestMapping("/user")
@Validated
public class UserController {

    @Autowired
    private UserService userService;

    /*
    * 注册
    * */
    @PostMapping("/register")
    public Result<Void> register(@Validated @RequestBody RegisterRequest request){
        userService.register(request);
        return Result.success(null);
    }

    /*
    * 登录
    * */
    @RateLimit(key = "login", window = 60, limit = 5)   // 1分钟最多5次
    @PostMapping("/login")
    public Result<String> login(@Validated @RequestBody LoginRequest request){
        return Result.success(userService.login(request));
    }
}
