# syntax=docker/dockerfile:1

# ---- Build stage: compile orders-api (and the modules it depends on) with the Maven Wrapper ----
# Exact patch tags (same major 25) so Dependabot (docker ecosystem) proposes each new Temurin build as a PR
FROM eclipse-temurin:25.0.5.1_2-jdk AS build
WORKDIR /workspace

# Wrapper + poms first so dependency resolution is cached independently of source changes
COPY mvnw ./
COPY .mvn .mvn
COPY pom.xml ./
COPY test-support/pom.xml test-support/
COPY orders-api/pom.xml orders-api/
# Every module the root pom lists must exist, even ones not built here
# (shipping-consumer is a contract-test consumer; api-tests is behind -Papi-tests)
COPY shipping-consumer/pom.xml shipping-consumer/
COPY api-tests/pom.xml api-tests/
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -pl orders-api -am dependency:go-offline -DskipTests || true

COPY test-support/src test-support/src
COPY orders-api/src orders-api/src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -pl orders-api -am package -DskipTests \
    && java -Djarmode=tools -jar orders-api/target/orders-api.jar extract --layers --launcher --destination /workspace/extracted

# ---- Runtime stage: JRE only, non-root, layered for better image caching ----
FROM eclipse-temurin:25.0.5.1_2-jre
# "apt-get upgrade" pulls Ubuntu security fixes newer than the base image, e.g. glibc 2.43-2ubuntu2.8 for
# CVE-2026-136270 (HIGH, Trivy 2026-12-11; 25.0.5.1_2-jre still ships 2.43-2ubuntu2.7). Keep it: it is cheap and
# closes the gap between a Ubuntu fix and the next Temurin rebuild.
RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app

COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER app
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
