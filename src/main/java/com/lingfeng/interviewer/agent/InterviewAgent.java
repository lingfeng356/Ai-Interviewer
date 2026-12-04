package com.lingfeng.interviewer.agent;

import com.lingfeng.interviewer.common.RedisKeyConstants;
import com.lingfeng.interviewer.dto.AgentReplyVO;
import com.lingfeng.interviewer.questionbank.QuestionBankService;
import com.lingfeng.interviewer.service.RagService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * ============================================================
 * InterviewAgent —— 面试官 Agent 的一轮执行
 * ============================================================
 *
 * 这个类只做一件事：
 *   生成"这一轮面试官要说的那句话"，并记录工具调用轨迹。
 *
 * 它不负责：写 Redis、TTS、组装 VO —— 那些仍在 InterviewServiceImpl#doReply 里。
 * 为什么这样切：
 *   Agent 模式和经典模式要共用同一段"落库 / 转语音 / 返回"的收尾代码，
 *   如果把收尾也放进 Agent，两条链路就会分叉，改一处漏一处。
 *
 * <pre>
 *   一次 Agent 调用发生了什么（工具循环）：
 *
 *   ① prompt(system + 历史 + tools) ──► LLM
 *                                          │
 *              ┌───────────────────────────┘
 *              ▼
 *        返回 tool_calls ? ──否──► 拿到最终文本，结束
 *              │是
 *              ▼
 *   ② 框架执行工具（searchResume / searchKnowledge ...）
 *              │
 *              ▼
 *   ③ 工具结果作为 ToolResponseMessage 追加进对话
 *              │
 *              └────────► 回到 ①（再次请求模型）
 *
 *   注意：这个循环由 Spring AI 的 ToolCallingManager 完成，不是我们手写的。
 *   模型可能一次返回多个 tool_calls，也可能连续调用多轮，直到它不再要工具。
 * </pre>
 *
 * ============================================================
 * 为什么没有手写 5 步循环？
 * ============================================================
 * 手写循环需要从注册中心拿到 ChatModel、自己构造 ToolResponseMessage、
 * 自己维护 tool_call_id 的对应关系；而当前 LlmProvider 只暴露 ChatClient。
 * 改接口的收益不抵风险，而且可观测性并没有损失——
 * 每一次工具调用都在 InterviewTools 里记了 trace。
 *
 * 步数/时间预算放在工具层（AgentTraceRecorder）：
 * 超限后工具返回"别再调了"的提示，等价于限步，且不依赖框架内部实现。
 *
 * ============================================================
 * 为什么失败要降级而不是抛异常？
 * ============================================================
 * Agent 依赖：模型支持工具调用、工具参数能解析、网络稳定。
 * 任何一环抖动，用户看到的就是"AI 报错了"。
 * 降级方案：去掉 tools，用经典 prompt 再要一次——功能退化但不中断。
 * 这就是 mode = FALLBACK 的由来，前端会显示"本轮已降级"。
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: 工具调用最多几次？怎么限制的？
 * A: 5 次 / 30 秒，由 AgentTraceRecorder 在工具入口拦截（exhausted），
 *    超限时工具返回一句"不要再调工具，直接提问"，把模型拉回正轨。
 *
 * Q: 模型不听话一直调工具怎么办？
 * A: 预算兜底；另外 prompt 里写了"本轮还剩 N 次"，并明确"不要为了显得认真而每轮都查"。
 *
 * Q: 降级之后还能再试 Agent 吗？
 * A: 能。降级只影响"本轮"，下一轮仍然走 Agent（除非你在会话里切了 CLASSIC）。
 */
@Slf4j
@Component
public class InterviewAgent {

    /** 本轮最多执行几次工具（超过就拦截，逼模型回到"提问"这条路上） */
    private static final int MAX_TOOL_CALLS = 5;

    /** 本轮工具执行的总时长预算（毫秒）——防止某个工具特别慢拖垮整轮 */
    private static final long TOOL_BUDGET_MS = 30_000L;

    /** 注入 prompt 的笔记条数上限（只带最近几条，避免 prompt 越来越长） */
    private static final int MEMO_IN_PROMPT = 8;

    @Autowired
    private RagService ragService;

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 一次生成的结果。
     *
     * text：这一轮要对候选人说的话（不含任何"我查了简历"之类的旁白）
     * meta：给前端的执行摘要（模式、步数、耗时、每一步的工具/参数/结果）
     */
    public record Outcome(String text, AgentReplyVO meta) {
    }

    /**
     * 生成一轮回复。
     *
     * @param ctx        已经准备好的上下文（messages / 阶段 / 简历）
     * @param chatClient 本回合使用的模型
     */
    public Outcome generate(ReplyContext ctx, ChatClient chatClient) {
        long startedAt = System.currentTimeMillis();

        // ============================================================
        // ① 准备本轮的执行环境
        // ============================================================
        // trace：预算守卫 + 轨迹记录（本轮新建，天然线程安全）
        // agentContext：工具能看到的上下文（窄化依赖，工具不需要知道整个 ReplyContext）
        // tools：每轮 new 一个！因为它持有本轮的 sessionId / 简历 / trace，做成单例会串场
        AgentTraceRecorder trace = new AgentTraceRecorder(MAX_TOOL_CALLS, TOOL_BUDGET_MS);
        AgentContext agentContext = new AgentContext(ctx);
        InterviewTools tools = new InterviewTools(
                agentContext, ragService, questionBankService, stringRedisTemplate, trace);

        // ============================================================
        // ② 读"面试官笔记"，拼成一段文本塞进 prompt
        // ============================================================
        // 笔记是前几轮 Agent 用 saveMemo 记下的观察（优点/不足/疑点），
        // 让面试官"记得"候选人之前的表现，避免重复提问、能针对薄弱点追问。
        // 读失败返回空串，不能影响本轮生成。
        String memoDigest = readMemoDigest(ctx.sessionId());

        String text;
        String mode = RedisKeyConstants.AGENT_MODE_AGENT;

        try {
            // ============================================================
            // ③ 核心调用：system(agent 版 prompt) + 历史 + 工具
            // ============================================================
            // .tools(tools) 背后发生的事：
            //   1. Spring AI 扫描对象上的 @Tool 方法，生成 ToolCallback（名字/描述/参数 Schema）
            //   2. 这些描述随请求发给模型 → 模型知道"我能调什么"
            //   3. 模型返回 tool_calls → 框架执行 → 结果回灌 → 再请求模型
            //   4. 直到模型不再返回 tool_calls，call() 才返回最终文本
            //
            // 所以"一次 reply = 1 次模型调用"不再成立，可能是 1 + N 次。
            text = chatClient.prompt()
                    .system(AgentPromptBuilder.agent(
                            ctx.stage(), ctx.answeredRounds(), memoDigest, trace.remaining()))
                    .messages(ctx.messages())
                    .tools(tools)
                    .call()
                    .content();

            // 空内容也要当失败：否则前端会出现一个空气泡，用户以为卡住了
            if (text == null || text.isBlank()) {
                throw new IllegalStateException("模型返回空内容");
            }
        } catch (Exception e) {
            // ============================================================
            // ④ 降级：去掉工具，用经典 prompt 再要一次
            // ============================================================
            // 这一步很重要——演示现场网络/模型抖动时，功能不能整个挂掉。
            // 只降级一次，不在降级里再套降级，避免无限重试。
            log.warn("Agent 执行失败，本轮降级为经典模式, sessionId={}, 原因={}",
                    ctx.sessionId(), e.toString());
            mode = RedisKeyConstants.AGENT_MODE_FALLBACK;
            text = chatClient.prompt()
                    .system(AgentPromptBuilder.classic(ctx.stage(), ctx.answeredRounds()))
                    .messages(ctx.messages())
                    .call()
                    .content();
        }

        // ============================================================
        // ⑤ 组装执行摘要（给前端轨迹面板）
        // ============================================================
        // steps 在降级时通常为 0：降级路径根本没带工具，这是符合预期的。
        AgentReplyVO meta = new AgentReplyVO();
        meta.setMode(mode);
        meta.setSteps(trace.count());
        meta.setElapsedMs(System.currentTimeMillis() - startedAt);
        meta.setToolCalls(trace.steps());

        return new Outcome(text, meta);
    }

    /**
     * 读取最近几条面试笔记，拼成给 prompt 用的一段文本。
     *
     * Redis 里存的是 "类型|轮次|内容"，例如：
     *   WEAKNESS|3|说用过 Redis，但答不出持久化方案
     *   STRENGTH|4|项目里的分页设计讲得清楚
     *
     * 这里转成：
     *   · [不足] 说用过 Redis，但答不出持久化方案
     *   · [优点] 项目里的分页设计讲得清楚
     */
    private String readMemoDigest(String sessionId) {
        try {
            String key = RedisKeyConstants.agentMemo(sessionId);
            Long size = stringRedisTemplate.opsForList().size(key);
            if (size == null || size == 0) {
                return "";
            }

            // 只取最近 MEMO_IN_PROMPT 条：越早的笔记参考价值越低，
            // 而且全量塞进 prompt 会让上下文越来越长。
            int from = (int) Math.max(0, size - MEMO_IN_PROMPT);
            List<String> raw = stringRedisTemplate.opsForList().range(key, from, size - 1);
            if (raw == null || raw.isEmpty()) {
                return "";
            }

            List<String> lines = new ArrayList<>();
            for (String item : raw) {
                // split(..., 3)：内容里可能还有 "|"，所以限制只切前两刀
                String[] parts = item.split("\\|", 3);
                if (parts.length < 3) {
                    continue;
                }
                lines.add("· [" + typeLabel(parts[0]) + "] " + parts[2]);
            }
            return String.join("\n", lines);
        } catch (Exception e) {
            // 笔记读不到不影响面试，降级为"没有笔记"
            log.warn("读取面试笔记失败, sessionId={}", sessionId, e);
            return "";
        }
    }

    /** 把存储用的英文类型转成中文标签（给模型读，中文更自然） */
    private String typeLabel(String type) {
        return switch (type) {
            case "STRENGTH" -> "优点";
            case "WEAKNESS" -> "不足";
            default -> "疑点";
        };
    }
}
