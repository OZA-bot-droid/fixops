# syntax=docker/dockerfile:1
# Build context: repository root
FROM gradle:8.14.3-jdk21 AS builder
ENV GRADLE_USER_HOME=/opt/gradle-cache
WORKDIR /home/gradle/project/workorder-service
COPY --chown=gradle:gradle workorder-service/settings.gradle workorder-service/build.gradle ./
COPY --chown=gradle:gradle workorder-service/src ./src
COPY --chown=gradle:gradle contracts/proto ../contracts/proto
RUN --mount=type=cache,id=fixops-gradle-8.14.3-v2,target=/opt/gradle-cache,sharing=locked,uid=1000,gid=1000 \
    gradle -g /opt/gradle-cache --no-daemon bootJar && \
    find build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -exec cp {} /tmp/app.jar \;
FROM eclipse-temurin:21-jre-jammy
# Apply available Ubuntu security updates
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home-dir /app app
COPY --from=builder /tmp/app.jar /app/app.jar
USER app
EXPOSE 8083 9093
ENTRYPOINT ["java","-XX:MaxRAMPercentage=70.0","-jar","/app/app.jar"]