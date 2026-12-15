# syntax=docker/dockerfile:1
# Estágio 1: compila e empacota
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
# O cache do ~/.m2 sobrevive entre builds (BuildKit): rebuilds não baixam tudo de novo
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY config ./config
COPY src ./src
# Os testes ficam fora da imagem: os de integração sobem um PostgreSQL com Testcontainers (precisam de Docker) e
# já rodam no CI (`./mvnw verify`). O Checkstyle continua valendo aqui.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

# Estágio 2: imagem final, só com o JRE e sem root
FROM eclipse-temurin:17-jre
WORKDIR /app
# Correções de segurança do sistema publicadas depois da imagem base (o CI barra HIGH/CRITICAL com correção)
RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 taskmind
COPY --from=build /app/target/taskmind-api-*.jar app.jar
USER taskmind
EXPOSE 8080
ENV SPRING_PROFILES_ACTIVE=prod
# Heap até 75% da memória do container (o padrão da JVM é só 25%)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
