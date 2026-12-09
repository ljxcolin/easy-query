#!/bin/bash
# 元数据表 + 演示账号/数据源/分片规则。
#
# 为什么手写建表而不是交给 hibernate 的 ddl-auto=update：
#   seed 数据必须在应用启动前就绪（DataSourceLoader 启动时读 data_source），
#   而 update 要等应用起来才执行，先插数据会因为没有表而失败。
# 因此这里的字段必须与实体保持一致：
#   com.easyquery.web.entity.UserEntity / DataSourceEntity / ShardingRuleEntity
set -euo pipefail

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" easyquery <<EOSQL
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS \`sys_user\` (
    \`id\`           BIGINT       NOT NULL AUTO_INCREMENT,
    \`phone\`        VARCHAR(32)  NOT NULL,
    \`nickname\`     VARCHAR(255) DEFAULT NULL,
    \`status\`       INT          NOT NULL DEFAULT 1,
    \`created_time\` DATETIME(6)  NOT NULL,
    \`updated_time\` DATETIME(6)  NOT NULL,
    PRIMARY KEY (\`id\`),
    UNIQUE KEY \`uk_sys_user_phone\` (\`phone\`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

CREATE TABLE IF NOT EXISTS \`data_source\` (
    \`id\`                BIGINT       NOT NULL AUTO_INCREMENT,
    \`user_id\`           BIGINT       NOT NULL,
    \`name\`              VARCHAR(64)  NOT NULL,
    \`url\`               VARCHAR(256) NOT NULL,
    \`username\`          VARCHAR(64)  NOT NULL,
    \`password\`          VARCHAR(128) NOT NULL,
    \`driver_class_name\` VARCHAR(128) NOT NULL DEFAULT 'com.mysql.cj.jdbc.Driver',
    \`maximum_pool_size\` INT          NOT NULL DEFAULT 10,
    \`minimum_idle\`      INT          NOT NULL DEFAULT 5,
    \`connection_timeout\` BIGINT      NOT NULL DEFAULT 30000,
    \`idle_timeout\`      BIGINT       NOT NULL DEFAULT 600000,
    \`created_time\`      DATETIME(6)  NOT NULL,
    \`updated_time\`      DATETIME(6)  NOT NULL,
    PRIMARY KEY (\`id\`),
    UNIQUE KEY \`uk_data_source_name\` (\`name\`),
    KEY \`idx_data_source_user\` (\`user_id\`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据源配置表';

CREATE TABLE IF NOT EXISTS \`sharding_rule\` (
    \`id\`               BIGINT       NOT NULL AUTO_INCREMENT,
    \`user_id\`          BIGINT       NOT NULL,
    \`name\`             VARCHAR(255) NOT NULL,
    \`strategy_type\`    VARCHAR(32)  NOT NULL,
    \`table_name\`       VARCHAR(64)  NOT NULL,
    \`sharding_column\`  VARCHAR(64)  NOT NULL,
    \`data_source_id\`   BIGINT       NOT NULL,
    \`data_source_name\` VARCHAR(64)  NOT NULL,
    \`strategy_config\`  TEXT         DEFAULT NULL,
    \`description\`      VARCHAR(256) DEFAULT NULL,
    \`created_time\`     DATETIME(6)  NOT NULL,
    \`updated_time\`     DATETIME(6)  NOT NULL,
    PRIMARY KEY (\`id\`),
    KEY \`idx_sharding_rule_ds\` (\`data_source_id\`),
    KEY \`idx_sharding_rule_user\` (\`user_id\`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='分片规则表';

CREATE TABLE IF NOT EXISTS `sql_query` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`          BIGINT       NOT NULL,
    `name`             VARCHAR(64)  NOT NULL,
    `data_source_id`   BIGINT       NOT NULL,
    `data_source_name` VARCHAR(64)  NOT NULL,
    `sql_content`      TEXT         NOT NULL,
    `description`      TEXT         DEFAULT NULL,
    `created_time`     DATETIME(6)  NOT NULL,
    `updated_time`     DATETIME(6)  NOT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_sql_query_ds` (`data_source_id`),
    KEY `idx_sql_query_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='保存的 SQL 查询';

-- ---------- 演示账号 ----------
-- 登录是「手机号 + 验证码」，验证码为模拟实现（接口直接返回，前端自动填充），
-- 因此这个账号等同于密码固定，仅用于本地演示。
INSERT INTO \`sys_user\` (\`id\`, \`phone\`, \`nickname\`, \`status\`, \`created_time\`, \`updated_time\`)
VALUES (1, '13800138000', '演示账号', 1, NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE \`nickname\` = VALUES(\`nickname\`);

-- ---------- 演示数据源 ----------
-- 主机名用 compose 服务名 mysql；账号与 .env 里的 ESQ_DB_* 保持一致（由本脚本注入）
INSERT INTO \`data_source\`
    (\`id\`, \`user_id\`, \`name\`, \`url\`, \`username\`, \`password\`,
     \`driver_class_name\`, \`maximum_pool_size\`, \`minimum_idle\`,
     \`connection_timeout\`, \`idle_timeout\`, \`created_time\`, \`updated_time\`)
VALUES (1, 1, 'demo-sharding',
        'jdbc:mysql://mysql:3306/demo?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true',
        '${MYSQL_USER}', '${MYSQL_PASSWORD}',
        'com.mysql.cj.jdbc.Driver', 10, 5, 30000, 600000, NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE
    \`url\` = VALUES(\`url\`),
    \`username\` = VALUES(\`username\`),
    \`password\` = VALUES(\`password\`);

-- ---------- 保存的 SQL 查询 ----------
INSERT INTO `sql_query`
    (`id`, `user_id`, `name`, `data_source_id`, `data_source_name`, `sql_content`, `description`,
     `created_time`, `updated_time`)
VALUES
    (1, 1, '跨两个分片按区间查订单', 1, 'demo-sharding',
     'SELECT * FROM t_order WHERE id BETWEEN 1200 AND 2800 ORDER BY id DESC LIMIT 10',
     '命中 t_order_1 与 t_order_2，由外层派生表统一排序分页', NOW(6), NOW(6)),
    (2, 1, '按分片键精确定位', 1, 'demo-sharding',
     'SELECT * FROM t_order WHERE id = 1500',
     '只命中 t_order_1', NOW(6), NOW(6)),
    (3, 1, '跨片聚合', 1, 'demo-sharding',
     'SELECT status, COUNT(*) AS cnt, SUM(amount) AS total FROM t_order GROUP BY status',
     '各分片只取原始行，聚合在外层整体重算', NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE
    `sql_content` = VALUES(`sql_content`);

-- ---------- 演示分片规则 ----------
-- RANGE：id 落在 [0,1000) → 后缀 0，[1000,2000) → 1，依此类推（共 4 片）
INSERT INTO \`sharding_rule\`
    (\`id\`, \`user_id\`, \`name\`, \`strategy_type\`, \`table_name\`, \`sharding_column\`,
     \`data_source_id\`, \`data_source_name\`, \`strategy_config\`, \`description\`,
     \`created_time\`, \`updated_time\`)
VALUES (1, 1, 't_order 按 id 区间分 4 片', 'RANGE', 't_order', 'id',
        1, 'demo-sharding',
        '{"rangeStart":0,"rangeStep":1000,"shardingStart":0}',
        '演示规则：id 0-999 走 t_order_0，1000-1999 走 t_order_1，2000-2999 走 t_order_2，3000-3999 走 t_order_3',
        NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE
    \`strategy_config\` = VALUES(\`strategy_config\`),
    \`description\` = VALUES(\`description\`);
EOSQL
