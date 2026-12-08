FROM eclipse-temurin:21-jre

WORKDIR /app
ARG JAR_FILE=target/quiz-app-backend-0.0.1-SNAPSHOT.jar
COPY --chown=10001:10001 ${JAR_FILE} /app/quizhub.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/quizhub.jar"]
