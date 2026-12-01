FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN mvn -B -ntp -pl services/checkin-service -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/checkin-service/target/*.jar app.jar
EXPOSE 8087
# Persistent H2 database: mount a volume on /data to keep it across container re-creations.
ENV TICKETFLOW_DATA_DIR=/data
# The HMAC secret is NOT baked into the image: pass TICKET_HMAC_SECRET at runtime.
ENTRYPOINT ["java", "-jar", "app.jar"]
