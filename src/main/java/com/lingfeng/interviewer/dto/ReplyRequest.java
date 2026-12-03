package com.lingfeng.interviewer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class ReplyRequest {

    @NotBlank(message = "sessionId不能为空")
    private String sessionId;
    @NotBlank(message = "回答不能为空")
    private String answer;

    /**
     * 客户端生成的幂等 id（一次「发送」一个）。
     * 超时重发时会带同一个值，后端据此回放上次结果，避免重复提问、重复计费。
     * 允许为空：老客户端不带也能正常回答。
     */
    private String messageId;
}
