package com.lingfeng.interviewer.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 限流注解（配合 RateLimitAspect 使用）。
 *
 * 【教学笔记】
 * 用法：@RateLimit(key="login", window=60, limit=5)
 * 含义：同一维度（默认 IP）在 60 秒内最多 5 次。
 *
 * 为什么定义注解而不是在每个方法里写 if：
 * 限流是“横切关注点”，注解 + AOP 能一处定义、多处复用，业务代码里看不到限流逻辑。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String key() default "";
    int window() default 60;
    int limit() default 10;
    LimitType type() default LimitType.IP;
}
