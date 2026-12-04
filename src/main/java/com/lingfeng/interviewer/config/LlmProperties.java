package com.lingfeng.interviewer.config;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 模型配置的载体（对应 application.yml 里的 llm.*）。
 *
 * 【教学笔记 · 为什么用 Map 而不是固定字段】
 * providers 是 Map<String, ProviderConfig>：
 * 以后加 qwen，只加 yml 配置，这个类一行都不用改。
 * 如果写成 deepseekApiKey / ollamaApiKey 这种固定字段，每加一个模型都要改类。
 *
 * 【配置长什么样】
 * llm:
 *   default-provider: deepseek
 *   providers:
 *     deepseek: { api-key, base-url, model }
 *     ollama:   { base-url, model }
 */
@Data
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "llm")
public class LlmProperties {

    private String defaultProvider;
    private Map<String,ProviderConfig> providers;

    //内部类
    @Data
    public static class ProviderConfig{
        private String apiKey;
        private String baseUrl;
        private String model;
    }
}
