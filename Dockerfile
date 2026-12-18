FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B package

FROM eclipse-temurin:17-jre-jammy AS jre
FROM redis:7-bookworm
COPY --from=jre /opt/java/openjdk /opt/java/openjdk
COPY --from=build /src/target/snipline-1.0.jar /app.jar
ENV PATH="/opt/java/openjdk/bin:${PATH}"
USER redis
EXPOSE 8080
ENTRYPOINT ["sh","-ec","if [ -z \"$REDIS_HOST\" ]; then redis-server --bind 127.0.0.1 --save '' --appendonly no --maxmemory 24mb --maxmemory-policy allkeys-lru --daemonize yes --logfile /dev/null; fi; exec java -XX:MaxRAMPercentage=55 -jar /app.jar"]
