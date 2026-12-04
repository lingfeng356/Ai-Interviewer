package com.lingfeng.interviewer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类。
 *
 * 【教学笔记 · 为什么只有 13 行】
 * @SpringBootApplication 是三个注解的组合：
 *   @SpringBootConfiguration  声明这是配置类
 *   @EnableAutoConfiguration  开启自动配置（Spring AI / MyBatis / Redis 的 Bean 靠它）
 *   @ComponentScan            扫描当前包及其子包
 *
 * 【最容易踩的坑】
 * 组件扫描范围 = com.lingfeng.interviewer 及其所有子包。
 * 所以 agent / questionbank / rabbitMQ 里的 @Component、@Service 才会被注册。
 * 如果哪天把某个类挪到这个包外面，它不会报错，只会“静默不生效”——
 * 这是新手排查半天也找不到原因的典型问题。
 *
 * 【启动顺序（简化）】
 * 读 application.yml → 创建 Bean（按依赖顺序）→ 启动内嵌 Tomcat
 * → 建 Redis/MySQL 连接池 → 注册 MQ 监听器
 */
@SpringBootApplication
public class AiInterviewerApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiInterviewerApplication.class, args);
    }

}
