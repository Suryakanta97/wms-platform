FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-inbound-service-*.jar app.jar
EXPOSE 8084
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
