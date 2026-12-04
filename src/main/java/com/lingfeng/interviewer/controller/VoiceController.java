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
 * 语音回答入口：一次请求走完 ASR → AI 回答 → TTS。
 *
 * 【教学笔记 · 为什么编排放在 Controller 而不是 Service】
 * 如果把它放进 InterviewService，就会变成 InterviewServiceImpl 依赖 VoiceService，
 * 而 VoiceServiceImpl 又可能需要 InterviewService —— 形成循环依赖。
 * 放在 Controller 这一层“组装”，两个 Service 互不认识。
 *
 * 【链路】
 * 1. speechToText：音频 → 文字（paraformer-v2）
 * 2. interviewService.reply：复用文字回答的整套逻辑（锁、历史、阶段）
 * 3. textToSpeech：回答 → mp3（cosyvoice-v1）
 * 4. 返回 { userText, aiText, aiAudio, stage, stageName }
 *
 * 【教学 · messageId】
 * 语音同样支持幂等：超时重发时带同一个 messageId，后端回放上次结果。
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