FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml ./
COPY src ./src
RUN mvn -B --no-transfer-progress -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 10001 labflow
COPY --from=build /app/target/labflow-backend-0.1.0-SNAPSHOT.jar app.jar
COPY container.security /app/container.security
USER labflow
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
