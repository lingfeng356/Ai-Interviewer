package com.lingfeng.interviewer.service;

import com.lingfeng.interviewer.dto.*;

import java.util.List;

/**
 * 面试服务的对外接口。
 *
 * 【教学笔记 · 为什么要接口】
 * Controller 依赖接口而不是实现，实现类里改数据库/换框架，Controller 不用动；
 * 单测也能用 mock 替换实现。
 *
 * 【default 方法】
 * reply(request) 是 reply(request, null) 的简写，给旧调用方（语音链路）用，
 * 这样加“请求级模型覆盖”时不用改所有调用点。
 */
public interface InterviewService {
    /**
     * 开始一场面试。
     *
     * @param mode AGENT / CLASSIC，为空按 AGENT 处理。AGENT 模式下每轮会先让模型
     *             自主调用工具（查简历 / 查知识库 / 记笔记），再给出问题。
     */
    StartInterviewVO start(Long resumeId, String provider, String requestId, String mode);

    /**
     * 回答 + AI 追问
     * @param overrideProvider L2 请求级覆盖：不为空时本回合临时用这个模型；
     *                         为空则用会话当前配置的模型（L1）
     */
    ReplyVO reply(ReplyRequest request, String overrideProvider);

    /**
     * 兼容旧调用（语音面试等），等价于不覆盖模型
     */
    default ReplyVO reply(ReplyRequest request) {
        return reply(request, null);
    }

    /**
     * L1 会话级热切换模型：更新会话的 provider，后续所有回合生效
     */
    void switchProvider(String sessionId, String provider);

    InterviewReportVO finish(String sessionId);

    InterviewReportVO report(String sessionId);

    /**
     * 校验该用户是否有权访问这场面试。
     * SSE 这类不能带请求头的场景，登录态由调用方从 query 里解析后传进来。
     */
    void assertOwner(String sessionId, Long userId);

    List<InterviewSessionVO> list();
}
