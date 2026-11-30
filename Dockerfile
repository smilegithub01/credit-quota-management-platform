# 银行信贷额度管控平台 - 多阶段构建

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# 先复制 pom 并预下载依赖，利用 Docker 层缓存
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/credit-quota-management-platform-1.0.0.jar app.jar

ENV TZ=Asia/Shanghai
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
