# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
# Maven Central 偶发 429（共享 IP 限流）：重试 5 次、线性退避
RUN set -e; ok=0; for i in 1 2 3 4 5; do \
      if mvn -q -B dependency:go-offline; then ok=1; break; fi; \
      echo "go-offline 第 $i 次失败，${i}0s 后重试"; sleep $((i * 10)); \
    done; [ "$ok" = "1" ]
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre
RUN apt-get update \
 && apt-get install -y --no-install-recommends fonts-noto-cjk curl \
 && rm -rf /var/lib/apt/lists/*
ENV TZ=Asia/Shanghai
WORKDIR /app
COPY --from=build /workspace/target/*.jar app.jar
RUN mkdir -p /app/storage/uploads /app/storage/results \
 && useradd -m studio && chown -R studio:studio /app
USER studio
EXPOSE 8080
# 健康检查端口跟随 SERVER_PORT（host 网络部署时可能不是 8080）
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
  CMD curl -fsS "http://localhost:${SERVER_PORT:-8080}/api/health" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=Asia/Shanghai", "-jar", "/app/app.jar"]
