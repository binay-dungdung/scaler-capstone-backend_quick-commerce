# One image per bootable module, from the jar Maven built and tested (the image never compiles code):
#
#   mvn -B package -DskipTests
#   docker build --build-arg SERVER=quick-commerce-server -t quick-commerce-server .
#   docker build --build-arg SERVER=search-server --build-arg HTTP_PORT=8090 --build-arg MANAGEMENT_PORT=8091 -t search-server .
#   docker build --build-arg SERVER=tracking-server --build-arg HTTP_PORT=8092 --build-arg MANAGEMENT_PORT=8093 -t tracking-server .
#
# compose.yaml and the CI workflow pass these arguments for each server.

# Java 17 runtime on Ubuntu 24.04 for amd64 and arm64, pinned by digest so a rebuild gets the same base until
# Dependabot proposes a new one
ARG BASE_IMAGE=eclipse-temurin:17-jre-noble@sha256:115348f555cbf3025f5e4815e942538d642038a74976b6236cd6130f3b039004

# Splits the fat jar into layers that change at different rates: libraries (about 120 MB), the Spring Boot loader,
# snapshot libraries (none today) and our own code, every module of the build (about 1.5 MB). A code change then
# rebuilds and pushes only that last layer.
FROM ${BASE_IMAGE} AS layers
ARG SERVER=quick-commerce-server
WORKDIR /build
COPY ${SERVER}/target/${SERVER}.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM ${BASE_IMAGE}
ARG SERVER=quick-commerce-server
ARG HTTP_PORT=8080
ARG MANAGEMENT_PORT=8081

LABEL org.opencontainers.image.title="${SERVER}" \
      org.opencontainers.image.source="https://github.com/binay-dungdung/scaler-capstone-backend_quick-commerce" \
      org.opencontainers.image.licenses="UNLICENSED"

# The app runs as its own user with no home and no shell, and can't write to its own files
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./

# Heap sized from the container's memory limit; the JVM exits on OutOfMemoryError so the orchestrator restarts it
# instead of leaving a half-working process. Secrets come as files in /run/secrets, one file per variable name
# (IDENTITY_JWT_PRIVATE_KEY, DB_PASSWORD, ...), so they stay out of the environment and docker inspect. Logs go to
# the console as ECS JSON, one line per event.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError" \
    SPRING_CONFIG_IMPORT="optional:configtree:/run/secrets/" \
    LOG_FORMAT=ecs

USER app
EXPOSE ${HTTP_PORT} ${MANAGEMENT_PORT}

# Exec form, so java is process 1 and gets SIGTERM directly: Spring Boot then stops taking requests, finishes the
# ones in flight and closes Kafka consumers and the database pool before exiting
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
