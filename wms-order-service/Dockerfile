FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-order-service-*.jar app.jar
EXPOSE 8087
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
