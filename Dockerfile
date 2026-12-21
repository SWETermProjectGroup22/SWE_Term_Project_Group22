# Build stage
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
# EVR-66: this step downloads Maven itself (the wrapper is only-script) and then the dependencies
# from Maven Central, each with a single attempt. The startup-time job builds without any cache
# (NFR-3), so one short network error failed the whole job (run 50136919352). The step is tried up
# to 3 times, 10 s and 20 s apart; if every attempt fails, the build still fails.
RUN chmod +x mvnw && for attempt in 1 2 3; do \
      ./mvnw -B -q dependency:go-offline && exit 0; \
      echo "EVR-66: Maven download failed (attempt $attempt of 3)"; \
      if [ "$attempt" -lt 3 ]; then sleep $((attempt * 10)); fi; \
    done; exit 1
COPY src src
RUN ./mvnw -B -q package -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
