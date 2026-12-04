package com.lingfeng.interviewer.config;

import org.springframework.ai.chat.client.ChatClient;

import java.util.Set;

/**
 * LLM 注册中心：按名字拿 ChatClient，业务层不用关心底层是哪个模型。
 */
/**
 * 模型注册中心的对外接口。
 *
 * 【教学笔记】
 * 调用方（InterviewServiceImpl、RagServiceImpl）只依赖这个接口，
 * 不关心底层是 DeepSeek 还是 Ollama。
 *
 * 三个方法：
 *   getClient(name)   按名字拿 ChatClient（内部懒加载 + 缓存）
 *   getDefault()      拿默认模型（llm.default-provider）
 *   availableProviders() 前端下拉框用，新增模型自动多一项
 */
public interface LlmProviderRegistry {

    /**
     * 按名字取 ChatClient。名字不区分大小写、会自动去空格。
     * 传入未注册的模型会抛 BusinessException。
     */
    ChatClient getClient(String providerName);

    /** 配置里 llm.default-provider 指定的那个模型 */
    ChatClient getDefault();

    /** 所有已注册的模型名，给前端下拉框动态展示用 */
    Set<String> availableProviders();
}
