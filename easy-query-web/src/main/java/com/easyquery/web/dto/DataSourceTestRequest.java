package com.easyquery.web.dto;

/**
 * 连接测试请求（入参 DTO）
 * <p>
 * 用于「新增/编辑弹窗里的测试连接」：数据源可能尚未保存，因此不能依赖运行时已加载的
 * {@code DataSourceEntry}，而是拿表单里的这份配置临时连一次。
 * </p>
 * <ul>
 *   <li>id 为空：纯临时配置测试（新增场景）</li>
 *   <li>id 非空：编辑场景，password 留空时回退使用库中已保存的密码</li>
 * </ul>
 *
 * @author easy-query
 */
public class DataSourceTestRequest {

    /** 数据源 ID（编辑场景必填，新增场景为空） */
    private Long id;

    /** 数据源名称 */
    private String name;

    /** JDBC 连接 URL */
    private String url;

    /** 数据库用户名 */
    private String username;

    /** 数据库密码：编辑场景留空表示使用已保存的密码 */
    private String password;

    /** 驱动类名 */
    private String driverClassName;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getDriverClassName() {
        return driverClassName;
    }

    public void setDriverClassName(String driverClassName) {
        this.driverClassName = driverClassName;
    }
}
