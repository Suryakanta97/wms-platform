FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-analytics-service-*.jar app.jar
EXPOSE 8090
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
