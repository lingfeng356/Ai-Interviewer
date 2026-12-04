package com.lingfeng.interviewer.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lingfeng.interviewer.common.BusinessException;
import com.lingfeng.interviewer.dto.LoginRequest;
import com.lingfeng.interviewer.dto.RegisterRequest;
import com.lingfeng.interviewer.entity.User;
import com.lingfeng.interviewer.mapper.UserMapper;
import com.lingfeng.interviewer.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 登录 / 注册。
 *
 * 【教学笔记 · 这条链路在干什么】
 * 1. 注册：查重 → BCrypt 加密 → 插入
 * 2. 登录：查用户 → BCrypt 校验 → 发 token
 *
 * 【为什么用 BCrypt 而不是 MD5】
 * MD5 是“快哈希”，GPU 每秒几十亿次，撞库极快；
 * BCrypt 是“慢哈希”且自带随机盐：同一个密码每次 encode 结果都不同，
 * 所以校验时必须用 matches()（它会从存储值里解析出盐再算），
 * 不能“把输入加密后和库里比字符串”。
 *
 * 【token 到底存在哪】
 * StpUtil.login(id) 建立 token → userId 的映射，
 * 默认存内存；本项目通过 SaTokenDaoConfig 换成了 Redis。
 * 所以重启后端不会掉线，多实例也能共享（详见 SaTokenDaoConfig 的注释）。
 */
@Service
public class UserServiceImpl implements UserService {

    @Autowired
    private UserMapper userMapper;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Override
    public void register(RegisterRequest request) {
        //1.检查用户名是否存在
        User exist = userMapper.selectOne(
                new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, request.getUsername())
        );
        if(exist != null){
            throw new BusinessException("用户名已存在");
        }

        //2.插入新用户
        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(encoder.encode(request.getPassword()));  // BCrypt 加密
        user.setNickname(request.getNickname());
        userMapper.insert(user);
    }

    @Override
    public String login(LoginRequest request) {
        //1.查用户
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, request.getUsername())
        );
        // 【教学】用户不存在和密码错误必须返回同一句话。
        // 如果分开提示（“用户不存在”/“密码错误”），攻击者就能枚举出哪些用户名存在。
        if (user == null || !encoder.matches(request.getPassword(), user.getPassword())) {
            throw new BusinessException("用户名或密码错误");
        }

        // 【教学】两行代码完成“发凭证”：
        //   login()         建立 token → userId 映射（Redis）
        //   getTokenValue() 取出 token 字符串返回给前端
        // 前端把它放进请求头 satoken，之后每个请求由 SaTokenConfig 里的拦截器校验。
        StpUtil.login(user.getId());
        return StpUtil.getTokenValue();
    }
}
