FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-api-gateway-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
