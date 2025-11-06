# 使用官方的OpenJDK 11镜像作为基础镜像
FROM openjdk:11-jre-slim

# 设置工作目录
WORKDIR /app

# 复制Maven构建的JAR文件到容器中
COPY target/wechat-keycloak-auth-0.0.1-SNAPSHOT.jar app.jar

# 暴露应用端口
EXPOSE 8899

# 设置JVM参数
ENV JAVA_OPTS="-Xmx512m -Xms256m"

# 运行应用
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]