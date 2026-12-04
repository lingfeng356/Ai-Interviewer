package com.lingfeng.interviewer.common;

/**
 * 限流维度。
 *
 * IP     ：按客户端 IP（默认，适合“防刷”）
 * GLOBAL ：全局共享配额（适合“保护下游”，比如整个服务每分钟最多调 1000 次模型）
 */
public enum LimitType {
    IP,
    GLOBAL;
}
