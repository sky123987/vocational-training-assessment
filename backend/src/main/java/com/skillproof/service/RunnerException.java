package com.skillproof.service;

/**
 * Runner 执行失败异常：用于把可读失败原因写回提交（FAILED），而不是抛出 500。
 */
public class RunnerException extends RuntimeException {

    public RunnerException(String message) {
        super(message);
    }

    public RunnerException(String message, Throwable cause) {
        super(message, cause);
    }
}