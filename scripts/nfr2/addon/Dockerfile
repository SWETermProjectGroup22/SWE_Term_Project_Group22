# The application jar is taken unchanged from the image built from the measured commit.
ARG APP
FROM ${APP} AS app
FROM eclipse-temurin:21-jdk AS addon
WORKDIR /w
COPY --from=app /app/app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --destination x
COPY src src
RUN javac -d out -cp "x/lib/*" src/nfr2/ExtraStudents.java
COPY META-INF out/META-INF
FROM ${APP}
COPY --from=addon /w/x /app/x
COPY --from=addon /w/out /app/addon
ENTRYPOINT ["java", "-cp", "/app/addon:/app/x/app.jar", "com.grup22.eventreg.CampusEventRegistrationApplication"]
