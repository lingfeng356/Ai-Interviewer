package com.lingfeng.interviewer.common;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;
import java.util.UUID;

/**
 * 限流切面：注解 → 拼 key → 执行 Lua → 决定放行或 429。
 *
 * 【教学笔记 · 为什么用 Lua 而不是先 GET 再 SET】
 * “查窗口内数量 + 判断 + 写入”必须原子执行。
 * 用 Redis 单命令拼不出来，分两步执行会出现“两个请求同时读到 9，都放行”的超卖式问题。
 * Lua 在 Redis 里单线程执行，天然原子。
 *
 * 【key 的构成】
 * rate_limit:{注解key}:{方法}:{ip 或 global}
 * 所以同一个 limit 配置在不同接口上互不影响。
 *
 * 【IP 怎么取】
 * X-Forwarded-For 的格式是 “客户端, 代理1, 代理2”，左边可伪造，
 * 只有最右边（最近的代理追加的）可信，所以从右往左取第一个有效地址。
 *
 * 【已知不足】
 * Redis 挂掉时，切面会直接抛异常（fail-closed），等于拒绝所有请求。
 * 更合理的是 fail-open（限流组件故障时不限流），需要额外处理。
 */
@Aspect
@Component
public class RateLimitAspect {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    private final DefaultRedisScript<Long> limitScript;

    public RateLimitAspect() {
        limitScript = new DefaultRedisScript<>();
        limitScript.setScriptSource(new ResourceScriptSource(
                new ClassPathResource("lua/rate_limit.lua")));
        limitScript.setResultType(Long.class);
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint,RateLimit rateLimit) throws Throwable{
        //1.拼key
        String methodName = joinPoint.getSignature().toShortString();
        String key = "rate_limit:" + rateLimit.key() + ":" + methodName;

        //2.根据维度拼后缀
        if(rateLimit.type() == LimitType.IP){
            key += ":" + getCLientIp();
        }else{
            key += ":global";
        }

        //3.执行lua脚本
        long now = System.currentTimeMillis();
        Long current = stringRedisTemplate.execute(
                limitScript,
                Collections.singletonList(key),
                String.valueOf(rateLimit.window() * 1000L),  // 秒转毫秒
                String.valueOf(rateLimit.limit()),
                String.valueOf(now),
                // 第 4 个参数是本次请求的唯一 id：ZSET 的 member 必须唯一，
                // 用时间戳会让同一毫秒的请求互相覆盖，导致计数偏少、限流失效
                UUID.randomUUID().toString()
        );

        //4.返回0表示被限流（429 而不是 500，前端能区分"被限流"和"真出错了"）
        if(current == null || current == 0){
            throw BusinessException.tooManyRequests("请求过于频繁，请稍后再试");
        }

        //5.放行
        return joinPoint.proceed();
    }

    //获取客户端IP
    private String getCLientIp(){
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if(attrs == null){
            return "unknow";
        }

        HttpServletRequest request = attrs.getRequest();
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank()) {
            // X-Forwarded-For 的格式是 "客户端, 代理1, 代理2"。
            // 左边的值客户端可以随便伪造，只有最右边一项是离我们最近的代理追加的，
            // 所以从右往左取第一个有效地址，取不到再退回 remoteAddr。
            String[] parts = ip.split(",");
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = parts[i].trim();
                if (!candidate.isEmpty() && !"unknown".equalsIgnoreCase(candidate)) {
                    return candidate;
                }
            }
        }
        return request.getRemoteAddr();
    }
}
