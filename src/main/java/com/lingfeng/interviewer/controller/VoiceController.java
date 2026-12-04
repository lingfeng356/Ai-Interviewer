package com.lingfeng.interviewer.controller;

import com.lingfeng.interviewer.common.Result;
import com.lingfeng.interviewer.dto.ReplyRequest;
import com.lingfeng.interviewer.dto.ReplyVO;
import com.lingfeng.interviewer.service.InterviewService;
import com.lingfeng.interviewer.service.VoiceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Base64;
import java.util.Map;

/**
 * ============================================================
 * VoiceController —— 语音回答入口（ASR → AI → TTS 一次走完）
 * ============================================================
 *
 * <pre>
 *  前端                本 Controller              VoiceService        InterviewService
 *  ────                ──────────────             ────────────        ────────────────
 *  POST /interview/voice
 *   (audio + sessionId + messageId)
 *        │
 *        ▼
 *   ① speechToText(audio) ─────────────► 落临时文件 → ASR → 删临时文件
 *        │  得到 userText
 *        ▼
 *   ② reply({sessionId, answer, messageId}) ───────────────────────► 复用文字回答的
 *        │                                                           锁/历史/阶段/幂等
 *        │  得到 ReplyVO（含 aiText）
 *        ▼
 *   ③ textToSpeech(aiText) ────────────► TTS → mp3 字节
 *        │
 *        ▼
 *   ④ 返回 { userText, aiText, aiAudio(base64), stage, stageName }
 * </pre>
 *
 * ============================================================
 * 为什么编排放在 Controller，而不是 InterviewService
 * ============================================================
 * 如果把它放进 InterviewService：
 *   InterviewServiceImpl 依赖 VoiceService，
 *   而 VoiceServiceImpl 又可能需要 InterviewService → 循环依赖。
 * 放在 Controller 这一层"组装"，两个 Service 互不认识，依赖方向清晰。
 *
 * ============================================================
 * 为什么 messageId 要透传
 * ============================================================
 * 语音同样会超时重发。带上同一个 messageId，第二次请求直接回放上次结果，
 * 不会重复识别、重复调模型、重复扣费。
 *
 * ============================================================
 * 面试常问
 * ============================================================
 * Q: 为什么语音要走"先转文字"再复用文字链路？
 * A: 避免为语音单独写一套锁/历史/阶段逻辑；转成文字后，所有规则自动复用。
 *
 * Q: 音频文件怎么处理？
 * A: 落临时文件（SDK 需要文件路径），识别完在 finally 里删除。
 *
 * Q: 为什么 aiAudio 用 base64 返回？
 * A: 前端直接 new Audio("data:audio/mp3;base64,...") 播放，省一次下载请求。
 *    代价是响应体变大，长回答要改成流式/URL。
 */
@RestController
@RequestMapping("/interview")
public class VoiceController {

    @Autowired
    private VoiceService voiceService;

    @Autowired
    private InterviewService interviewService;

    //在controller类编排防止循环依赖
    @PostMapping("/voice")
    public Result<Map<String, Object>> voiceInterview(
            @RequestParam String sessionId,
            @RequestParam(required = false) String messageId,
            @RequestParam MultipartFile audio) {

        // 1. ASR
        String userText = voiceService.speechToText(audio);

        // 2. 走面试流程
        ReplyRequest request = new ReplyRequest();
        request.setSessionId(sessionId);
        request.setAnswer(userText);
        // 语音同样支持幂等：超时重发时后端回放上次结果
        request.setMessageId(messageId);
        ReplyVO reply = interviewService.reply(request);

        // 3. TTS
        byte[] aiAudio = voiceService.textToSpeech(reply.getMessage());

        // 4. 返回（stage / stageName 透传，前端要用它显示"当前在哪个环节"）
        return Result.success(Map.of(
                "userText", userText,
                "aiText", reply.getMessage(),
                "aiAudio", Base64.getEncoder().encodeToString(aiAudio),
                "stage", reply.getStage() == null ? "" : reply.getStage(),
                "stageName", reply.getStageName() == null ? "" : reply.getStageName()
        ));
    }
}