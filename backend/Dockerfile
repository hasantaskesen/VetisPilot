# VetisPilot backend – built and run in two stages.
# 1) build: compiles the jar with the Maven wrapper (tests run in CI, so they are skipped here)
# 2) run:   only a small Java 21 runtime and the jar, as a normal (non-root) user

FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src/ src/
RUN ./mvnw -B -q -DskipTests package && cp target/vetispilot-backend-*.jar /app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S vetis && adduser -S vetis -G vetis
USER vetis
WORKDIR /app
COPY --from=build /app.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"UP"' || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
