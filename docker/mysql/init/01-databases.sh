#!/bin/bash
# 建演示用的业务库。
#
# 元数据库 easyquery 已由 MySQL 官方入口脚本按 MYSQL_DATABASE 创建并授权，
# 这里只补一个 demo 库（分片表都放在这个库里：EasyQuery 的分片是「同库多表」，
# 一个数据源对应一个连接池，跨库分片不在当前范围内）。
set -euo pipefail

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" <<EOSQL
CREATE DATABASE IF NOT EXISTS \`demo\`
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
GRANT ALL PRIVILEGES ON \`demo\`.* TO '${MYSQL_USER}'@'%';
FLUSH PRIVILEGES;
EOSQL
