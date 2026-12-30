FROM eclipse-temurin:21-jre

WORKDIR /app
COPY app.jar app.jar

ENV TZ=Asia/Shanghai \
    JAVA_TOOL_OPTIONS="-Xmx512m -Duser.timezone=Asia/Shanghai"

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
