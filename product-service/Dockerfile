
# Stage 1: Build the Spring Boot application
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app

COPY pom.xml .
COPY src ./src

RUN mvn -B -DskipTests package

# Stage 2: Run the packaged application as non-root
FROM eclipse-temurin:21-jre

# Create a dedicated non-root runtime user
RUN groupadd --system spring \
    && useradd --system --gid spring --no-create-home \
       --shell /usr/sbin/nologin spring \
    && mkdir -p /app \
    && chown spring:spring /app

WORKDIR /app

COPY --from=build --chown=spring:spring /app/target/*.jar app.jar

# Run the application without root privileges
USER spring:spring

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]
