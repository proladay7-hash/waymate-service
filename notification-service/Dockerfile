# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-jammy AS builder
WORKDIR /build
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN sed -i 's/\r$//' ./mvnw && chmod +x ./mvnw
COPY src src
RUN ./mvnw clean package -DskipTests -B

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 1001 app
WORKDIR /app
COPY --from=builder /build/target/notification-service-*.jar /app/app.jar
USER 1001
ENV SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8784 \
    POSTGRES_HOST=postgres \
    REDIS_HOST=redis \
    KAFKA_BOOTSTRAP_SERVERS=kafka:19092
EXPOSE 8784
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD curl -fs http://localhost:8784/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
