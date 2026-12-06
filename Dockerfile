# Stage 1: build the jar with Gradle on JDK 21
FROM gradle:8.5-jdk21 AS build
WORKDIR /app

# Wrapper first so the dependency layer is cached independently of src
COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle hash.gradle ./
COPY src src

# Tests run before deploy (CI / local), not inside the image build
RUN chmod +x ./gradlew
RUN ./gradlew clean build -x test

# Stage 2: minimal JRE-only runtime image
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# NZ timezone — shifts, weeks and ICS export all reason about local dates
ENV TZ=Pacific/Auckland

# Only the jar — no source, no gradle cache in the final image
COPY --from=build /app/build/libs/*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
