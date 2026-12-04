package com.lingfeng.interviewer.controller;

import com.lingfeng.interviewer.common.BusinessException;
import com.lingfeng.interviewer.common.RateLimit;
import com.lingfeng.interviewer.common.Result;
import com.lingfeng.interviewer.config.LlmProviderRegistry;
import com.lingfeng.interviewer.dto.*;
import com.lingfeng.interviewer.mapper.InterviewSessionMapper;
import com.lingfeng.interviewer.service.InterviewService;
import com.lingfeng.interviewer.sse.SseManager;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.validation.constraints.NotNull;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.awt.*;
import java.util.List;
import java.util.Set;

/**
 * ============================================================
 * InterviewController —— 面试相关 HTTP 入口
 * ============================================================
 *
 * 这个类只做三件事：收参数 → 加注解（限流/校验）→ 转发给 Service。
 * 任何业务逻辑都不写在这里。
 *
 * <pre>
 *  接口一览（METHOD PATH 说明 鉴权方式）
 *  ─────────────────────────────────────────────────────────────
 *  POST /interview/start      开始面试（requestId 幂等）      拦截器
 *  POST /interview/reply      回答 + 追问（10 次/分钟）       拦截器 + 限流
 *  POST /interview/provider   会话级热切换模型                拦截器
 *  GET  /interview/providers  可用模型列表（前端下拉框）      拦截器
 *  POST /interview/finish     结束面试（异步评分）            拦截器
 *  GET  /interview/report     查报告（可能"生成中"）          拦截器
 *  GET  /interview/list       我的面试列表                    拦截器
 *  GET  /interview/sse        评分进度推送                    token 走 query
 * </pre>
 *
 * ============================================================
 * 三个容易踩的点
 * ============================================================
 * 1. /sse 为什么排除在拦截器之外
 *    浏览器原生 EventSource 不能自定义请求头，带不了 satoken。
 *    所以它把 token 放 query，Controller 里用 StpUtil.getLoginIdByToken 手动校验，
 *    再调用 assertOwner 确认"这场面试是你的"。
 *
 * 2. finish 为什么是 POST
 *    它修改会话状态（ONGOING → FINISHED），不是幂等读操作。
 *
 * 3. start 为什么要求 requestId
 *    没有它，用户双击就会创建两场面试、两份报告。
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: Controller 为什么这么薄？
 * A: 业务规则要能被复用和单测；放 Controller 里就只能靠 HTTP 测。
 *
 * Q: 参数校验在哪做？
 * A: @Validated + DTO 上的 @NotBlank 等注解，失败由 GlobalExceptionHandler 转成 400。
 */
@Validated
@RestController
@RequestMapping("/interview")
public class InterviewController {

    @Autowired
    private SseManager sseManager;

    @Autowired
    private InterviewService interviewService;

    @Autowired
    private LlmProviderRegistry llmProviderRegistry;

    /*
    * 开启一场新面试
    * mode 可选：AGENT（默认，模式化 Agent 面试）/ CLASSIC（改造前的固定轮次模式）
    * */
    @PostMapping("/start")
    public Result<StartInterviewVO> start(@NotNull(message = "resumeId不能为空") @RequestParam Long resumeId,
                                          @RequestParam(required = false) String provider,
                                          @RequestParam(required = false) String requestId,
                                          @RequestParam(required = false) String mode){
        return Result.success(interviewService.start(resumeId, provider, requestId, mode));
    }

    /*
    * 候选人回答，ai继续提问
    * */
    @RateLimit(key = "interview_reply", window = 60, limit = 10)  // 1分钟最多10轮
    @PostMapping("/reply")
    public Result<ReplyVO> reply(@Validated @RequestBody ReplyRequest request,
                                 @RequestParam(required = false) String provider){
        // provider 可选：仅本回合临时指定模型(L2)；不传则用会话当前模型(L1)
        return Result.success(interviewService.reply(request, provider));
    }

    /*
    * 运行时热切换模型（会话级 L1）：切换后后续所有回合都用新模型
    * */
    @PostMapping("/provider")
    public Result<Void> switchProvider(@RequestParam String sessionId,
                                       @RequestParam String provider){
        interviewService.switchProvider(sessionId, provider);
        return Result.success(null);
    }

    /*
    * 当前注册中心里所有可用的模型
    * 前端下拉框用它来渲染 —— 以后新增模型，前端不用改代码就会多出这个选项
    * */
    @GetMapping("/providers")
    public Result<Set<String>> providers(){
        return Result.success(llmProviderRegistry.availableProviders());
    }

    /*
    完成面试，生成报告
    */
    @PostMapping("/finish")
    public Result<InterviewReportVO> finish(@RequestParam String sessionId){
        return Result.success(interviewService.finish(sessionId));
    }

    //查看本场面试报告
    @GetMapping("/report")
    public Result<InterviewReportVO> report(@RequestParam String sessionId){
        return Result.success(interviewService.report(sessionId));
    }

    /*
    * 查看面试列表记录
    * */
    @GetMapping("/list")
    public Result<List<InterviewSessionVO>> list(){
        return Result.success(interviewService.list());
    }

    //Sse：报告生成进度
    // 第二个参数让 SseManager 在连接建立时补发一次 Redis 里缓存的进度（刷新页面不丢进度）
    // 注意：EventSource 不能自定义请求头，所以 token 只能走 query，并在方法里显式校验
    @GetMapping(value = "/sse",produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sse(@RequestParam String sessionId,
                          @RequestParam(required = false) String token){
        Long userId = requireUserId(token);
        interviewService.assertOwner(sessionId, userId);
        return sseManager.create(sessionId, sessionId);
    }

    /** 从 query 里的 token 还原登录用户；无效直接 403 */
    private Long requireUserId(String token) {
        Object loginId = StpUtil.getLoginIdByToken(token);
        if (loginId == null) {
            throw BusinessException.forbidden("登录状态已失效，请重新登录");
        }
        return Long.valueOf(loginId.toString());
    }
}
