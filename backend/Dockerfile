# syntax=docker/dockerfile:1
# MediCore backend: built with Maven, run on a small Java 21 runtime.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
# The Maven download cache is kept between builds, so only the first build downloads the libraries.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
ENV JAVA_OPTS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75"
EXPOSE 8080
# Runs as an ordinary user, not root.
RUN useradd --system --no-create-home --uid 10001 medicore
USER 10001
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
