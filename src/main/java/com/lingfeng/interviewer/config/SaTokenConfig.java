package com.lingfeng.interviewer.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 鉴权拦截器配置。
 *
 * 【教学笔记 · 这是一个“白名单”写法】
 * 只拦 /interview、/resume、/rag 三类路径，其他路径默认放行。
 * 所以登录/注册（/user/**）不用 exclude 也能访问。
 *
 * 【这种写法的隐患】
 * 以后新增任何 Controller，只要忘了把路径加进 addPathPatterns，它就是“裸奔”的。
 * 更稳的写法是拦 "/**"，再把公开路径列进 excludePathPatterns。
 *
 * 【为什么 /interview/sse 必须排除】
 * 浏览器原生 EventSource 不能自定义请求头，带不了 satoken；
 * 所以它改成“token 放 query，在 Controller 里手动校验”。
 */
@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/interview/**", "/resume/**", "/rag/**")
                .excludePathPatterns("/auth/**", "/interview/sse");
    }
}
