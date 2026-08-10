# syntax=docker/dockerfile:1
# 多阶段构建：构建阶段用 Maven+JDK21 打 jar，运行阶段只带 JRE21。
# jar 内含 src/main/resources/static/app.html（同源前端）。key 只在 docker run 时经 --env-file 注入，绝不入镜像。
# --mount=type=cache 持久化 Maven 本地仓库（~/.m2），依赖只下一次、后续构建复用，
# 既加速又避免每次构建重新拉依赖时的网络抖动导致失败。
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jdk
WORKDIR /app
# P3 真测试执行：JUnit 5 独立控制台 jar（编译 + 运行 @Test，支持多文件/包结构）。
ADD --chmod=0644 https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/1.10.2/junit-platform-console-standalone-1.10.2.jar /opt/junit.jar
# 安全隔离沙箱：非 root 用户 + 独立沙箱目录（LLM 生成代码在此降权编译/运行，隔离数据卷与机密）
RUN useradd -r -M -s /usr/sbin/nologin -u 1001 sandbox && mkdir -p /sandbox && chown sandbox:sandbox /sandbox && chmod 770 /sandbox
# P0-1 真实仓库接入：需要 git（clone 目标仓库、产出 diff、建分支提交）
RUN apt-get update && apt-get install -y --no-install-recommends git ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && git config --system user.email "harness@acme.local" \
    && git config --system user.name "研发能效Harness" \
    && git config --system --add safe.directory '*'
COPY --from=build /app/target/java-harness-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar", "--server.port=8080"]
