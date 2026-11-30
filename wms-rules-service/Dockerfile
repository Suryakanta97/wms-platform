FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-rules-service-*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
