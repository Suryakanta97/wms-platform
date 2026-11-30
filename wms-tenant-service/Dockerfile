FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-tenant-service-*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
