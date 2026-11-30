package com.lingfeng.interviewer.service.impl;

import com.alibaba.dashscope.audio.asr.recognition.Recognition;
import com.alibaba.dashscope.audio.asr.recognition.RecognitionParam;
import com.alibaba.dashscope.audio.tts.SpeechSynthesizer;
import com.alibaba.dashscope.audio.tts.SpeechSynthesisParam;
import com.alibaba.dashscope.audio.tts.SpeechSynthesisResult;
import com.alibaba.dashscope.utils.Constants;
import com.lingfeng.interviewer.common.BusinessException;
import com.lingfeng.interviewer.service.VoiceService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.nio.ByteBuffer;


//TODO：先看懂
@Slf4j
@Service
public class VoiceServiceImpl implements VoiceService {

    @Value("${spring.ai.dashscope.api-key}")
    private String apiKey;

    @PostConstruct
    public void init() {
        // DashScope 的 TTS（cosyvoice）在 2.22.5 里没有 per-request 的 apiKey 入口，
        // 只能通过 Constants 这个全局静态变量传；ASR 是显式传参的。
        // 这是 SDK 的限制，不是想要的写法 —— 同一个 JVM 里多套 Key 会互相覆盖。
        // 至少做到两点：只赋值一次，且绝不把 Key 打进日志。
        Constants.apiKey = apiKey;
    }

    //asr语音转文本
    @Override
    public String speechToText(MultipartFile audio) {

        File tempFile = null;
        try {
            // 把 MultipartFile 写到临时文件
            tempFile = File.createTempFile("asr-", ".wav");
            audio.transferTo(tempFile);

            RecognitionParam param = RecognitionParam.builder()
                    .model("paraformer-v2")
                    .apiKey(apiKey)
                    .build();

            Recognition recognizer = new Recognition();
            return recognizer.call(param, tempFile);
        } catch (Exception e) {
            throw new BusinessException("语音识别失败: " + e.getMessage());
        } finally {
            // 必须放 finally：识别抛异常时临时文件也要删，
            // 否则跑久了 /tmp 会被几百个 wav 占满
            if (tempFile != null && tempFile.exists() && !tempFile.delete()) {
                log.warn("临时音频文件删除失败: {}", tempFile.getAbsolutePath());
            }
        }
    }

    //tts文本转语音
    @Override
    public byte[] textToSpeech(String text) {
        SpeechSynthesisParam param = SpeechSynthesisParam.builder()
                .model("cosyvoice-v1")
                .text(text)
                .parameter("voice", "longxiaochun")
                .parameter("format", "mp3")
                .build();

        SpeechSynthesizer synthesizer = new SpeechSynthesizer();
        ByteBuffer audio = synthesizer.call(param);   // 直接返回 ByteBuffer
        byte[] bytes = new byte[audio.remaining()];
        audio.get(bytes);
        return bytes;
    }
}