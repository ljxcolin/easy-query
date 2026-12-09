#!/bin/bash
# 演示分片库：4 张物理表 + 4000 行样例数据。
#
# 数据分布刻意与 02-metadata.sh 里的 RANGE 规则对齐，方便验证路由：
#   t_order_0 → id 0-999   t_order_1 → id 1000-1999
#   t_order_2 → id 2000-2999   t_order_3 → id 3000-3999
# 于是 WHERE id BETWEEN 1200 AND 2800 应当只命中 t_order_1 与 t_order_2。
#
# 注意 heredoc 用引号形式（<<'EOSQL'）：存储过程里的 $$ 不能被 shell 当成 PID 展开。
set -euo pipefail

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" demo <<'EOSQL'
SET NAMES utf8mb4;

DROP TABLE IF EXISTS `t_order_0`;
DROP TABLE IF EXISTS `t_order_1`;
DROP TABLE IF EXISTS `t_order_2`;
DROP TABLE IF EXISTS `t_order_3`;

CREATE TABLE `t_order_0` (
    `id`           BIGINT        NOT NULL COMMENT '订单 ID（分片键）',
    `user_id`      BIGINT        NOT NULL COMMENT '用户 ID',
    `status`       TINYINT       NOT NULL COMMENT '状态：0-待支付 1-已支付 2-已取消',
    `amount`       DECIMAL(10,2) NOT NULL COMMENT '金额',
    `created_time` DATETIME      NOT NULL COMMENT '创建时间',
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单表分片 0';

CREATE TABLE `t_order_1` LIKE `t_order_0`;
CREATE TABLE `t_order_2` LIKE `t_order_0`;
CREATE TABLE `t_order_3` LIKE `t_order_0`;

DELIMITER $$
CREATE PROCEDURE seed_orders()
BEGIN
    DECLARE i INT DEFAULT 0;
    DECLARE shard INT;
    WHILE i < 4000 DO
        SET shard = FLOOR(i / 1000);
        SET @stmt = CONCAT(
            'INSERT INTO `t_order_', shard, '` (`id`, `user_id`, `status`, `amount`, `created_time`) VALUES (',
            i, ', ', (i % 50) + 1, ', ', (i % 3), ', ', ((i % 97) + 1) * 1.5, ', ',
            'DATE_ADD(''2026-01-01'', INTERVAL ', (i % 365), ' DAY))'
        );
        PREPARE s FROM @stmt;
        EXECUTE s;
        DEALLOCATE PREPARE s;
        SET i = i + 1;
    END WHILE;
END$$
DELIMITER ;

CALL seed_orders();
DROP PROCEDURE seed_orders;
EOSQL
