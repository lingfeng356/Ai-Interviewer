package com.lingfeng.interviewer.common;

/**
 * Redis key 集中管理。
 *
 * 【教学笔记 · 命名规范】
 * 业务:子类型:id，例如 interview:history:{sessionId}、agent:memo:{sessionId}。
 * 好处：能用 interview:* 一次看清某类数据，也方便按前缀批量清理。
 *
 * 【本项目用到的 key】
 * interview:history:{sid}       对话历史（List，7 天 TTL）
 * interview:mode:{sid}          本场模式 AGENT/CLASSIC
 * interview:reply:lock:{sid}    回答互斥锁
 * interview:reply:idem:{sid}:{msgId}  回答幂等缓存（10 分钟）
 * interview:request{requestId}  开始面试的幂等映射（注意这里少了冒号，属历史遗留）
 * interview:progress:{sid}      评分进度缓存（10 分钟）
 * agent:memo:{sid}              面试官笔记（List）
 *
 * 【面试常问】
 * - 为什么 key 要统一管理？（避免各处手拼字符串，改一处漏一处）
 */
public class RedisKeyConstants {

    private RedisKeyConstants(){
    }

    public static final String INTERVIEW_HISTORY = "interview:history:";
    public static final String INTERVIEW_START = "interview:start:";
    public static final String INTERVIEW_REQUEST = "interview:request";
    /** 评估进度缓存：SSE 断线/刷新页面后可以恢复进度显示 */
    public static final String INTERVIEW_PROGRESS = "interview:progress:";

    /** 回答问题时的互斥锁：同一场面试不允许并发提问，否则会交错写对话历史 */
    public static final String INTERVIEW_REPLY_LOCK = "interview:reply:lock:";

    /** 本场面试使用的模式（AGENT / CLASSIC），开面试时写入，7 天有效 */
    public static final String INTERVIEW_MODE = "interview:mode:";

    /** 面试官 Agent 的工作记忆（对候选人的观察笔记） */
    public static final String AGENT_MEMO = "agent:memo:";

    /** 回答幂等：同一场面试 + 同一个 messageId 只处理一次，重复请求回放上次结果 */
    public static final String INTERVIEW_REPLY_IDEM = "interview:reply:idem:";

    /* 模式取值：对外也用这些字符串，避免各处硬编码 */
    public static final String AGENT_MODE_AGENT = "AGENT";
    public static final String AGENT_MODE_CLASSIC = "CLASSIC";
    /** 只在响应里出现：本轮 Agent 失败、已降级为经典模式 */
    public static final String AGENT_MODE_FALLBACK = "FALLBACK";

    public static String interviewHistory(String sessionId){
        return INTERVIEW_HISTORY + sessionId;
    }

    public static String interviewStart(String requestId){
        return INTERVIEW_START + requestId;
    }

    public static String interviewRequest(String requestId){
        return INTERVIEW_REQUEST + requestId;
    }

    public static String interviewProgress(String sessionId){
        return INTERVIEW_PROGRESS + sessionId;
    }

    public static String interviewReplyLock(String sessionId){
        return INTERVIEW_REPLY_LOCK + sessionId;
    }

    public static String interviewMode(String sessionId){
        return INTERVIEW_MODE + sessionId;
    }

    public static String agentMemo(String sessionId){
        return AGENT_MEMO + sessionId;
    }

    public static String interviewReplyIdem(String sessionId, String messageId){
        return INTERVIEW_REPLY_IDEM + sessionId + ":" + messageId;
    }
}
