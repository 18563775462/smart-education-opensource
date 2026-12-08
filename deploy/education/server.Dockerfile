ARG JAVA_IMAGE=eclipse-temurin:25-jre-noble@sha256:3f2223fe04b750aa5a8179e29b5c9a1ddf7665fc9bb08bfe11ad01d143bc13a5
FROM ${JAVA_IMAGE}
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 education \
    && useradd --uid 10001 --gid 10001 --no-create-home education \
    && install -d -o 10001 -g 10001 /app /app/data /app/logs /app/uploads
WORKDIR /app
# Only the sanitized deployment jar, never target/ or local profiles.
COPY server.jar /app/server.jar
ENV TZ=Asia/Shanghai HOME=/app \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8" \
    SPRING_PROFILES_ACTIVE=container
USER 10001:10001
EXPOSE 48080
HEALTHCHECK --interval=30s --timeout=5s --start-period=180s --retries=5 \
    CMD curl --fail --silent --max-time 4 http://127.0.0.1:48080/actuator/health > /dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/server.jar"]
