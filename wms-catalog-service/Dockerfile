FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-catalog-service-*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
