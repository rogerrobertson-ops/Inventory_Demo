# syntax=docker/dockerfile:1

# ---- Build stage: compile and package the Spring Boot jar ----------------------------------
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /workspace

# Resolve dependencies first so they are cached until pom.xml changes
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
# Tests run in CI (GitHub Actions); the image build only packages
RUN mvn -B -q package -DskipTests

# ---- Runtime stage: JRE only, non-root -----------------------------------------------------
FROM eclipse-temurin:21-jre

RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /workspace/target/inventory-service.jar app.jar

USER app
EXPOSE 8080

# Size the heap from the container's memory limit (ECS task memory, Docker --memory)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
