package com.lingfeng.interviewer.entity;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class InterviewSession {

    private Long id;
    private String sessionId;
    private String status;
    private LocalDateTime createdTime;
    private Long resumeId;
    private Long userId;
    private String provider;

    /**
     * 对话历史快照（JSON 数组）。
     * Redis 里的历史过期或丢失时，用这份快照回填，避免面试阶段回退。
     */
    private String historySnapshot;
}
