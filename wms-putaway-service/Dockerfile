FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-putaway-service-*.jar app.jar
EXPOSE 8086
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
