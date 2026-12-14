FROM eclipse-temurin:21-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443

WORKDIR /app
ARG JAR_FILE=target/quiz-app-backend-0.0.1-SNAPSHOT.jar
COPY --chown=10001:10001 ${JAR_FILE} /app/quizhub.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/quizhub.jar"]
