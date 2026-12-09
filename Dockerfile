# 【已废弃】请使用 docker/Dockerfile.backend
#
# 这个 Dockerfile 只适用于「先在宿主机 mvn package 出 jar，再打镜像」的旧流程：
# 它直接 COPY easy-query-web/target/easy-query-web.jar，宿主机没构建过就会失败，
# 且基础镜像写死为某个内网镜像源。
#
# docker/Dockerfile.backend 是多阶段自包含构建（容器内跑 Maven），
# docker-compose.yml 用的就是它。
FROM mirror.ccs.tencentyun.com/library/eclipse-temurin:21-jre
WORKDIR /app
COPY easy-query-web/target/easy-query-web.jar ./
ENTRYPOINT ["/bin/sh", "-c", "java ${JAVA_OPTS} -jar /app/easy-query-web.jar"]
