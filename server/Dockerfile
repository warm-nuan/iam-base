# ---- 构建阶段：Maven + JDK 21 ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# 依赖走阿里云镜像（国内网络直连 Maven Central 极慢；海外构建可删掉此行用默认 Central）
RUN mkdir -p /root/.m2 && printf '%s' \
    '<settings><mirrors><mirror><id>aliyun</id><mirrorOf>central</mirrorOf>' \
    '<url>https://maven.aliyun.com/repository/public</url></mirror></mirrors></settings>' \
    > /root/.m2/settings.xml
# 先单独拷 pom 下载依赖，充分利用镜像层缓存；cache mount 让 pom 变更后也不必重下
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2/repository mvn -q -DskipTests dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2/repository mvn -q -Dmaven.test.skip=true package

# ---- 运行阶段：仅 JRE ----
FROM eclipse-temurin:21-jre
WORKDIR /app
# createdAt/updatedAt 等自动填充取 JVM 时区，固定东八区
ENV TZ=Asia/Shanghai
COPY --from=build /build/target/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
