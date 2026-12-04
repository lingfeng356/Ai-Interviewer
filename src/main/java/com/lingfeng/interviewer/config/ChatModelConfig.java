package com.lingfeng.interviewer.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 手工构建两个模型客户端（DeepSeek / Ollama）。
 *
 * 【教学笔记 · 为什么要自己 new，不让 starter 自动配置】
 * 1. 我们的 key/baseUrl/model 来自自定义配置 llm.providers.*，不是 starter 约定的前缀
 * 2. 需要显式开启 ToolCallingManager（Agent 的工具循环靠它）
 * 3. Ollama 没有 apiKey，构造方式和 DeepSeek 不一样
 *
 * 【Bean 名字很重要】
 * 分别叫 deepseekChatModel / ollamaChatModel，
 * Provider 里用 @Qualifier 点名注入——否则 Spring AI 也可能自动配置出同类型 Bean，导致冲突。
 *
 * 【面试常问】
 * - ToolCallingManager 是干什么的？（模型返回 tool_calls 后，由它执行工具并回灌结果）
 * - observationRegistry(NOOP) 是什么？（关掉指标采集，减少开销）
 */
@Configuration
public class ChatModelConfig {

    @Autowired
    private LlmProperties llmProperties;

    @Bean("deepseekChatModel")
    public DeepSeekChatModel deepSeekChatModel(){
        LlmProperties.ProviderConfig config = llmProperties.getProviders().get("deepseek");
        DeepSeekApi deepSeekApi = DeepSeekApi.builder()
                .apiKey(config.getApiKey())
                .baseUrl(config.getBaseUrl())
                .build();

        return DeepSeekChatModel.builder()
                .deepSeekApi(deepSeekApi)
                .defaultOptions(DeepSeekChatOptions.builder()
                        .model(config.getModel())
                        .build())
                .toolCallingManager(ToolCallingManager.builder().build())
                .retryTemplate(RetryUtils.DEFAULT_RETRY_TEMPLATE)
                .observationRegistry(ObservationRegistry.NOOP)
                .build();
    }

    @Bean("ollamaChatModel")
    public OllamaChatModel ollamaChatModel() {
        LlmProperties.ProviderConfig config = llmProperties.getProviders().get("ollama");

        OllamaApi ollamaApi = OllamaApi.builder()
                .baseUrl(config.getBaseUrl())
                .build();

        return OllamaChatModel.builder()
                .ollamaApi(ollamaApi)
                .defaultOptions(OllamaOptions.builder()
                        .model(config.getModel())
                        .build())
                .build();
    }
}
