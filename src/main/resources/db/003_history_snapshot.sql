-- ------------------------------------------------------------
-- 会话历史快照：Redis 里的对话历史过期/丢失后，用它回填。
--
-- 背景：
-- 对话历史存在 Redis（7 天 TTL），而 interview_session 一直是 ONGOING。
-- Redis 过期后再回答，answeredRounds 会从 0 开始，面试直接退回"自我介绍"。
-- 现在每次写历史都会同步一份 JSON 数组到这一列，准备回答时若 Redis 为空就回填。
-- ------------------------------------------------------------

ALTER TABLE `interview_session`
    ADD COLUMN `history_snapshot` LONGTEXT NULL
        COMMENT '对话历史快照(JSON数组)，用于 Redis 失效后恢复' AFTER `provider`;
