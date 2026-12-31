# syntax=docker/dockerfile:1
# ------------------------------------------------------------------------------
# Build Stage
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-jammy AS builder

WORKDIR /build

# Copy Maven wrapper and POM first for layer caching
COPY pom.xml mvnw ./
COPY .mvn .mvn

# Make wrapper executable (handling CRLF line endings from Windows)
RUN sed -i 's/\r$//' ./mvnw && chmod +x ./mvnw

# Copy source code and build executable jar
COPY src src
RUN ./mvnw clean package -DskipTests -B

# ------------------------------------------------------------------------------
# Runtime Stage
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-jammy

WORKDIR /app

# Install curl, wget, ca-certificates, ffmpeg (for 480p video scaling), and official megacmd for Mega.nz cloud storage
RUN apt-get update && apt-get install -y --no-install-recommends curl wget ca-certificates libfuse2 ffmpeg \
    && wget -q https://mega.nz/linux/repo/xUbuntu_22.04/amd64/megacmd-xUbuntu_22.04_amd64.deb \
    && apt-get install -y --no-install-recommends ./megacmd-xUbuntu_22.04_amd64.deb \
    && rm megacmd-xUbuntu_22.04_amd64.deb \
    && rm -rf /var/lib/apt/lists/*

# Copy built application jar from builder stage
COPY --from=builder /build/target/waymate-service-*.jar /app/waymate-service.jar

# Configuration defaults
ENV SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8781 \
    SERVER_ADDRESS=0.0.0.0 \
    POSTGRES_HOST=postgres \
    POSTGRES_PORT=5432 \
    REDIS_HOST=redis \
    REDIS_PORT=6379 \
    REDIS_PASSWORD= \
    KAFKA_BOOTSTRAP_SERVERS=kafka:19092 \
    AI_AGENT_URL=http://waymate-agent:8000

EXPOSE 8781

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD curl -f http://localhost:8781/api/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/waymate-service.jar"]
