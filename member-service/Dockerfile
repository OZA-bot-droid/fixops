# syntax=docker/dockerfile:1
# Build context: individual Java service directory
FROM gradle:8.14.3-jdk21 AS builder
ENV GRADLE_USER_HOME=/opt/gradle-cache
WORKDIR /home/gradle/project
COPY --chown=gradle:gradle settings.gradle build.gradle ./
COPY --chown=gradle:gradle src ./src
RUN --mount=type=cache,id=fixops-gradle-8.14.3-v2,target=/opt/gradle-cache,sharing=locked,uid=1000,gid=1000 \
    gradle -g /opt/gradle-cache --no-daemon bootJar && \
    find build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -exec cp {} /tmp/app.jar \;
FROM eclipse-temurin:21-jre-jammy
# Security updates and TLS certificate maintenance
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y \
        --no-install-recommends \
        ca-certificates \
        openssl \
    && update-ca-certificates \
    && test -s "$JAVA_HOME/lib/security/cacerts" \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home-dir /app app
COPY --from=builder /tmp/app.jar /app/app.jar
USER app
EXPOSE 8081
ENTRYPOINT ["java","-XX:MaxRAMPercentage=70.0","-jar","/app/app.jar"]