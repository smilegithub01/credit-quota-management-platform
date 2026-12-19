# 银行信贷额度管控平台 - 多阶段构建

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# 先复制 pom 并预下载依赖，利用 Docker 层缓存（增加重试以应对 Maven Central 偶发 429 限流）
COPY pom.xml .
RUN set -eux; \
    for attempt in 1 2 3; do \
      if mvn -B -q dependency:go-offline; then \
        break; \
      fi; \
      if [ "$attempt" -eq 3 ]; then \
        exit 1; \
      fi; \
      sleep $((attempt * 10)); \
    done

COPY src ./src
RUN set -eux; \
    for attempt in 1 2 3; do \
      if mvn -B -q clean package -DskipTests; then \
        break; \
      fi; \
      if [ "$attempt" -eq 3 ]; then \
        exit 1; \
      fi; \
      sleep $((attempt * 10)); \
    done

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/credit-quota-management-platform-1.0.0.jar app.jar

ENV TZ=Asia/Shanghai
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
