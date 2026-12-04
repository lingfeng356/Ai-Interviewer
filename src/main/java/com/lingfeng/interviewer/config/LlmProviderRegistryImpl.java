package com.lingfeng.interviewer.config;

import com.lingfeng.interviewer.common.BusinessException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * ============================================================
 * LlmProviderRegistryImpl —— 模型注册中心（SPI 版）
 * ============================================================
 *
 * 问题：项目支持 DeepSeek / Ollama，以后还想加 qwen、通义、智谱。
 * 如果写成 switch(名字){ case "deepseek": ... }，每加一个模型都要改分发代码。
 *
 * <pre>
 *   改造前：调用方 ──► switch(provider) ──► new DeepSeekChatModel / new OllamaChatModel
 *                     （新增模型 = 改 switch + 改枚举 + 改配置）
 *
 *   改造后：调用方 ──► LlmProviderRegistry.getClient(name)
 *                              │
 *                              ▼
 *                     Map&lt;name, LlmProvider&gt;   ← Spring 把实现类自动收集成 List
 *                              │
 *                              ▼
 *                     provider.chatClient()（懒加载 + 缓存）
 *                     （新增模型 = 加一个 @Component 实现类 + 加配置）
 * </pre>
 *
 * ============================================================
 * 新增一个模型要改哪几处
 * ============================================================
 * 1. application.yml：llm.providers.xxx 加 api-key / base-url / model
 * 2. ChatModelConfig：加 @Bean("xxxChatModel")（每个厂商 SDK 不一样）
 * 3. 新建 XxxProvider implements LlmProvider，@Component，name() 返回 "xxx"
 * 不需要改：本类、Controller、前端下拉框（都读接口，自动多一项）
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: 注册中心怎么"自动收集"的？
 * A: 构造器参数 List<LlmProvider>，Spring 会把容器里所有实现按类型注入进来，
 *    我们在构造器里按 name() 建成 Map。
 *
 * Q: ChatClient 为什么要缓存？
 * A: 它是无状态的（不持有对话），构建一次反复用即可；每次 new 会重复建 HTTP 客户端。
 *
 * Q: 模型名不存在会怎样？
 * A: 抛 BusinessException（400），前端拿到"不支持的模型"提示，而不是 500。
 *
 * Q: normalize 有什么用？
 * A: 前端可能传 "DeepSeek " 或 "DEEPSEEK"，统一 trim + 小写后匹配。
 */
@Component
public class LlmProviderRegistryImpl implements LlmProviderRegistry {

    /**
     * 模型名 -> 提供者。
     * Spring 启动时会把容器里所有 LlmProvider 实现收集成 List 传进构造器，
     * 我们这里是"建花名册"，不是"手工登记"。
     */
    private final Map<String, LlmProvider> providerMap;

    /**
     * 模型名 -> 已经构建好的 ChatClient。
     * ChatClient 是无状态的，所以构建一次缓存起来复用即可（懒加载）。
     * 用 ConcurrentHashMap 是因为它会被多线程并发访问。
     */
    private final Map<String, ChatClient> clientCache = new ConcurrentHashMap<>();

    private final LlmProperties llmProperties;

    public LlmProviderRegistryImpl(List<LlmProvider> providers, LlmProperties llmProperties) {
        this.llmProperties = llmProperties;

        // 用每个实现自己声明的 name() 当 key，建成一张表
        // 第三个参数是"key 冲突时怎么办"：保留先注册的那个（正常不会冲突）
        this.providerMap = providers.stream()
                .collect(Collectors.toMap(
                        LlmProvider::name,
                        Function.identity(),
                        (first, second) -> first));
    }

    @Override
    public ChatClient getClient(String providerName) {
        String key = normalize(providerName);

        LlmProvider provider = providerMap.get(key);
        if (provider == null) {
            // 这里抛 BusinessException（400），前端能拿到友好提示
            throw new BusinessException("不支持的模型: " + providerName);
        }

        // computeIfAbsent：第一次用到才构建，之后直接拿缓存
        return clientCache.computeIfAbsent(key, k -> provider.chatClient());
    }

    @Override
    public ChatClient getDefault() {
        return getClient(llmProperties.getDefaultProvider());
    }

    @Override
    public Set<String> availableProviders() {
        return providerMap.keySet();
    }

    /**
     * 去空格 + 转小写。
     * 这样前端传 "DeepSeek"、" deepseek " 都能对上，不用调用方自己处理。
     */
    private String normalize(String providerName) {
        return providerName == null ? "" : providerName.trim().toLowerCase();
    }
}
