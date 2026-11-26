package com.easyquery.web.vo;

/**
 * 连接测试结果（出参 VO）
 * <p>
 * 测试失败属于业务结果而非接口异常，因此接口统一返回 200，由 {@code success} 表达成败，
 * {@code message} 携带可直接展示给用户的失败原因。
 * </p>
 *
 * @author easy-query
 */
public class ConnectionTestResult {

    /** 是否连接成功 */
    private boolean success;

    /** 结果描述：成功为「连接成功」，失败为具体原因 */
    private String message;

    /** 耗时（毫秒） */
    private long elapsedMs;

    public static ConnectionTestResult ok(long elapsedMs) {
        ConnectionTestResult result = new ConnectionTestResult();
        result.success = true;
        result.message = "连接成功";
        result.elapsedMs = elapsedMs;
        return result;
    }

    public static ConnectionTestResult fail(String message, long elapsedMs) {
        ConnectionTestResult result = new ConnectionTestResult();
        result.success = false;
        result.message = message;
        result.elapsedMs = elapsedMs;
        return result;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(long elapsedMs) {
        this.elapsedMs = elapsedMs;
    }
}
