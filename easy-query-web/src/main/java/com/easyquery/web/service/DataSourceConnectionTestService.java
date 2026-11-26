package com.easyquery.web.service;

import com.easyquery.web.dto.DataSourceTestRequest;
import com.easyquery.web.entity.DataSourceEntity;
import com.easyquery.web.vo.ConnectionTestResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 数据源连接测试服务
 * <p>
 * 面向「新增 / 编辑弹窗里的测试连接」：数据源可能还没保存，运行时也没有对应的
 * {@code DataSourceEntry}，所以这里不走连接池，而是用 JDBC 直连开一次短连接验证。
 * </p>
 * <p>
 * 之所以不复用 {@code DatabaseAdapter}：适配器的 {@code init} 会创建一个 HikariDataSource，
 * 仅为了测一次连接就建池既慢又会留下需要回收的资源。
 * </p>
 *
 * @author easy-query
 */
@Service
public class DataSourceConnectionTestService {

    private static final Logger logger = LoggerFactory.getLogger(DataSourceConnectionTestService.class);

    /** 驱动层登录超时（秒） */
    private static final int LOGIN_TIMEOUT_SECONDS = 8;

    /** 整体兜底超时（秒），防止驱动不遵守登录超时时把请求线程拖死 */
    private static final int MAX_WAIT_SECONDS = 15;

    /** 校验连接有效性的超时（秒） */
    private static final int VALIDATE_TIMEOUT_SECONDS = 3;

    private static final AtomicInteger THREAD_INDEX = new AtomicInteger();

    private static final ExecutorService TEST_EXECUTOR = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable);
        thread.setName("ds-conn-test-" + THREAD_INDEX.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });

    private final DataSourceService dataSourceService;

    @Autowired
    public DataSourceConnectionTestService(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    /**
     * 用表单配置测试一次连接
     *
     * @param request 连接配置
     * @param userId  当前登录用户 ID（编辑场景用于校验归属）
     * @return 测试结果
     */
    public ConnectionTestResult test(DataSourceTestRequest request, Long userId) {
        String url = trimToNull(request.getUrl());
        String username = trimToNull(request.getUsername());
        String driverClassName = trimToNull(request.getDriverClassName());

        if (url == null || username == null || driverClassName == null) {
            return ConnectionTestResult.fail("连接 URL、用户名、驱动类不能为空", 0);
        }

        // 编辑场景：密码留空表示不修改，测试时回退使用库中已保存的密码
        String password = request.getPassword();
        if ((password == null || password.isEmpty()) && request.getId() != null) {
            DataSourceEntity existing = dataSourceService.findById(request.getId());
            if (existing == null || !Objects.equals(existing.getUserId(), userId)) {
                return ConnectionTestResult.fail("数据源不存在或无权访问", 0);
            }
            password = existing.getPassword();
        }

        final String finalPassword = password == null ? "" : password;
        final long start = System.currentTimeMillis();

        try {
            Future<Boolean> future = TEST_EXECUTOR.submit(() -> connect(url, username, finalPassword, driverClassName));
            boolean connected = future.get(MAX_WAIT_SECONDS, TimeUnit.SECONDS);
            long elapsed = System.currentTimeMillis() - start;
            return connected
                    ? ConnectionTestResult.ok(elapsed)
                    : ConnectionTestResult.fail("连接失败，请检查连接 URL、用户名与密码", elapsed);
        } catch (TimeoutException e) {
            long elapsed = System.currentTimeMillis() - start;
            logger.warn("连接测试超时（{}ms）：url={}", elapsed, maskUrl(url));
            return ConnectionTestResult.fail("连接超时，请确认 IP 与端口公网可访问", elapsed);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ConnectionTestResult.fail("连接测试被中断", System.currentTimeMillis() - start);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            Throwable cause = e.getCause() == null ? e : e.getCause();
            logger.warn("连接测试失败（{}ms）：url={}, 原因={}", elapsed, maskUrl(url), cause.getMessage());
            return ConnectionTestResult.fail(humanMessage(cause), elapsed);
        }
    }

    /**
     * 建立一次短连接并校验有效性
     *
     * @return 是否可用
     */
    private boolean connect(String url, String username, String password, String driverClassName) throws Exception {
        // 确保驱动已注册（JDBC 4 会自动注册，这里显式加载以兼容老驱动并对缺失驱动给出明确提示）
        Class.forName(driverClassName);
        DriverManager.setLoginTimeout(LOGIN_TIMEOUT_SECONDS);

        try (Connection connection = DriverManager.getConnection(url, username, password)) {
            return connection.isValid(VALIDATE_TIMEOUT_SECONDS);
        }
    }

    /**
     * 把 JDBC 异常翻译成用户能看懂的提示，同时避免把完整堆栈抛给前端
     */
    private String humanMessage(Throwable cause) {
        String message = cause.getMessage();
        if (message == null || message.isEmpty()) {
            return cause.getClass().getSimpleName();
        }
        if (message.contains("Access denied")) {
            return "用户名或密码错误";
        }
        if (message.contains("Unknown database")) {
            return "数据库不存在，请检查连接 URL 中的库名";
        }
        if (message.contains("Communications link failure") || message.contains("Connect timed out")
                || message.contains("Connection refused") || message.contains("connect timed out")) {
            return "无法连接，请确认 IP 与端口公网可访问且未被防火墙拦截";
        }
        if (message.contains("ClassNotFound") || cause instanceof ClassNotFoundException) {
            return "驱动类不可用：" + message;
        }
        // 原始信息可能含内网地址等，截断后返回
        return message.length() > 200 ? message.substring(0, 200) : message;
    }

    /**
     * 日志脱敏：只保留 jdbc 类型与主机，去掉账号密码等查询参数
     */
    private String maskUrl(String url) {
        int separator = url.indexOf('?');
        String base = separator > 0 ? url.substring(0, separator) : url;
        return base.length() > 120 ? base.substring(0, 120) : base;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
