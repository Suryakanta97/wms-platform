FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY target/wms-picking-service-*.jar app.jar
EXPOSE 8088
ENTRYPOINT ["java", "-XX:+UseZGC", "-jar", "app.jar"]
