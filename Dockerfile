FROM eclipse-temurin:21-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25

# Apply Ubuntu's fixes for CVE-2026-150246 to the account utilities.
RUN apt-get update \
    && apt-get install -y --no-install-recommends --only-upgrade \
        login=1:4.13+dfsg1-4ubuntu3.4 passwd=1:4.13+dfsg1-4ubuntu3.4 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
ARG JAR_FILE=target/quiz-app-backend-0.0.1-SNAPSHOT.jar
COPY --chown=10001:10001 ${JAR_FILE} /app/quizhub.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/quizhub.jar"]
