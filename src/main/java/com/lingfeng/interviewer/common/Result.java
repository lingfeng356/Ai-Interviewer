package com.lingfeng.interviewer.common;

import lombok.Data;

/**
 * 统一返回结构：{ code, message, data }。
 *
 * 【教学笔记 · code 不是 HTTP 状态码】
 * 全站正常响应的 HTTP 都是 200，业务成功/失败看 code：
 *   200 成功、400 参数/业务错误、401 未登录、403 无权限、429 限流、500 兜底
 * 例外：NotLoginException 在 GlobalExceptionHandler 里会返回真正的 HTTP 401。
 *
 * 【面试常问】
 * - 为什么不直接用 HTTP 状态码？（业务错误种类多，状态码不够用；前端处理更统一）
 */
@Data
public class Result<T> {
    private int code;
    private String message;
    private T data;

    public static <T> Result<T> success(T data) {
        Result<T> r = new Result<>();
        r.setCode(200);
        r.setMessage("success");
        r.setData(data);
        return r;
    }

    public static <T> Result<T> error(String message) {
        return error(500, message);
    }

    /** 带错误码的失败返回：业务异常、未登录、限流等都走这个 */
    public static <T> Result<T> error(int code, String message) {
        Result<T> r = new Result<>();
        r.setCode(code);
        r.setMessage(message);
        return r;
    }
}
