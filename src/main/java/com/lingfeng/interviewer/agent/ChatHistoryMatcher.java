package com.lingfeng.interviewer.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * 从 Redis 里的对话历史（“user:...” / “assistant:...”）还原成问答对，并按关键词匹配。
 *
 * 为什么抽成纯函数：
 * 1. 不依赖 Redis 和 Spring，可以直接单测；
 * 2. 历史格式的解析规则集中在一处，工具方法只负责取数据和拼文本。
 *
 * 历史的结构是：assistant(开场白) → user → assistant → user → ...
 * 所以一条 assistant 加上它后面那条 user，就是一轮完整问答。
 */
/**
 * ============================================================
 * ChatHistoryMatcher —— Redis 对话历史的解析工具
 * ============================================================
 *
 * 纯函数、无状态：不依赖 Spring、不碰 Redis，可以直接单测。
 *
 * <pre>
 *  Redis List 里的真实样子（顺序 = 时间顺序）：
 *
 *   [0] assistant:你好，我是本次面试官，请先做个自我介绍。
 *   [1] user:我叫张三，学软件工程，做过一个二手交易平台……
 *   [2] assistant:你说做过订单系统，具体怎么保证库存不超卖？
 *   [3] user:用了 CAS 乐观锁，版本号比对……
 *   [4] assistant:如果并发冲突比较多，重试会不会拖慢响应？
 *
 *   opening()       → [0] 的内容（幂等命中时重放给前端）
 *   answeredCount() → 2（只数 user 开头的，开场白不算）
 *   pairs()         → [(user,assistant), (user,assistant), ...]
 *   match("库存")    → 命中 [2][3] 的片段（searchHistory 工具用）
 * </pre>
 *
 * ============================================================
 * 为什么单独抽出来
 * ============================================================
 * 1. 这些逻辑被 Service 和工具复用（InterviewServiceImpl 算轮数、InterviewTools 查历史）
 * 2. 都是纯函数 → 可以单测，不需要起 Spring、不需要 Redis
 * 3. 格式只在这里定义：以后 history 里加 "system:" 之类，只改这一个类
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: 为什么用 "role:" 前缀而不是 JSON 存？
 * A: List + 前缀足够表达顺序和角色，读写都是一次 Redis 操作；
 *    JSON 要整段反序列化，改一条还得重写整段。
 *
 * Q: 轮数怎么算才准？
 * A: 只数 user 开头的条目；开场白和 AI 追问都不算，否则阶段会提前跳。
 */
public final class ChatHistoryMatcher {

    private ChatHistoryMatcher() {
    }

    /**
     * @param questionNo 第几问（1 开始，开场白算第 1 问）
     * @param question   面试官问的话
     * @param answer     候选人的回答
     */
    public record QaPair(int questionNo, String question, String answer) {
    }

    /**
     * 取开场白：历史里第一条 assistant 消息。
     * 幂等命中时要用它把"开场白"重放给前端，而不是返回一句提示语。
     */
    public static String opening(List<String> raw) {
        if (raw == null) {
            return null;
        }
        for (String item : raw) {
            if (item != null && item.startsWith("assistant:")) {
                return item.substring("assistant:".length()).trim();
            }
        }
        return null;
    }

    /** 候选人回答了几轮：只数 user 条数，开场白（assistant）不算 */
    public static int answeredCount(List<String> raw) {
        if (raw == null) {
            return 0;
        }
        int count = 0;
        for (String item : raw) {
            if (item != null && item.startsWith("user:")) {
                count++;
            }
        }
        return count;
    }

    /** 把原始历史还原成问答对（末尾还没被回答的那一问不会出现在结果里） */
    public static List<QaPair> pairs(List<String> raw) {
        List<QaPair> result = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }

        String pendingQuestion = null;
        int questionNo = 0;
        for (String item : raw) {
            if (item == null) {
                continue;
            }
            int idx = item.indexOf(':');
            if (idx < 0) {
                continue;
            }
            String role = item.substring(0, idx);
            String content = item.substring(idx + 1).trim();

            if ("assistant".equals(role)) {
                pendingQuestion = content;
                questionNo++;
            } else if ("user".equals(role) && pendingQuestion != null) {
                result.add(new QaPair(questionNo, pendingQuestion, content));
                pendingQuestion = null;
            }
        }
        return result;
    }

    /**
     * 关键词匹配（问题或回答命中都算），只保留最近 limit 条。
     * 取最近的而不是最早的：重复提问通常发生在“记不清刚才问过什么”的时候。
     */
    public static List<QaPair> match(List<String> raw, String keyword, int limit) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        if (kw.isEmpty() || limit <= 0) {
            return List.of();
        }

        List<QaPair> hits = new ArrayList<>();
        for (QaPair pair : pairs(raw)) {
            if (pair.question().toLowerCase().contains(kw)
                    || pair.answer().toLowerCase().contains(kw)) {
                hits.add(pair);
            }
        }

        if (hits.size() > limit) {
            return new ArrayList<>(hits.subList(hits.size() - limit, hits.size()));
        }
        return hits;
    }
}
