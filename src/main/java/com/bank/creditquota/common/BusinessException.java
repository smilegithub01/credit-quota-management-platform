package com.bank.creditquota.common;

/**
 * 业务异常：携带面向用户的中文错误信息，由全局异常处理器统一转换为响应。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(String message) {
        this(400, message);
    }

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
