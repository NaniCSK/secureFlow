# syntax=docker/dockerfile:1
# notification-service: multi-stage build -> small JRE image running as a non-root user.

# ---- build ----
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src ./src
# The Maven cache is a BuildKit cache mount: dependencies are downloaded once, not per build.
# No progress bars, but errors stay visible; failed downloads are retried (CI fetches from scratch).
RUN --mount=type=cache,target=/root/.m2     sh ./mvnw -B --no-transfer-progress -Daether.connector.http.retryHandler.count=5 package -DskipTests

# ---- run ----
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S secureflow && adduser -S secureflow -G secureflow
WORKDIR /app
COPY --from=build /workspace/target/*.jar app.jar
USER secureflow

EXPOSE 8084
# Container-aware heap size; override or extend with JAVA_OPTS.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

# Ready = the app is up and its dependencies (database) answer.
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=6     CMD wget -qO- http://localhost:8084/actuator/health/readiness > /dev/null || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
