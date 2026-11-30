FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-inventory-service-*.jar app.jar
EXPOSE 8085
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
