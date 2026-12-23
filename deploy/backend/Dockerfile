FROM maven:3.9.11-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn package -DskipTests -B

FROM eclipse-temurin:21-jre-noble
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN groupadd -r ledgerflow && useradd -r -g ledgerflow ledgerflow
COPY --from=builder /app/target/*.jar app.jar
USER ledgerflow
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
