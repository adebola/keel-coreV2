# Multi-stage build for the data-plane deployable.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -q -B -ntp -pl apps/core-financial-app -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
# OpenTelemetry Java agent - auto-instruments HTTP, JDBC, Kafka, Spring at startup.
ADD https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v2.11.0/opentelemetry-javaagent.jar /app/otel-agent.jar
COPY --from=build /src/apps/core-financial-app/target/*.jar /app/app.jar
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -javaagent:/app/otel-agent.jar"
ENV OTEL_SERVICE_NAME="core-financial-app"
ENV OTEL_EXPORTER_OTLP_ENDPOINT="http://otel-collector:4317"
ENV OTEL_LOGS_EXPORTER="otlp"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
