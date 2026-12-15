# Les montages BuildKit « rw » sont temporaires. Seuls les résultats copiés
# hors de /src restent dans les couches, sans node_modules ni sources.
FROM node:24-bookworm-slim AS console
RUN --mount=type=bind,source=frontend,target=/src,rw \
    --mount=type=cache,target=/root/.npm \
    cd /src && npm ci --no-audit --no-fund && npm run build && cp -R dist /dist

FROM eclipse-temurin:25-jdk-alpine AS backend
# La CI exécute verify séparément avec Docker pour Testcontainers. Le build
# embarque la console dans le JAR, qui la sert sur la même origine que /api.
RUN --mount=type=bind,target=/src,rw \
    --mount=type=bind,from=console,source=/dist,target=/dist \
    --mount=type=cache,target=/root/.m2 \
    cd /src && mkdir -p src/main/resources/static \
    && cp -R /dist/. src/main/resources/static/ \
    && sh mvnw -B -ntp -Dmaven.test.skip=true package \
    && cp target/order-tracking.jar /app.jar

FROM eclipse-temurin:25-jre-alpine
COPY --from=backend --chmod=0444 /app.jar /app.jar
# Le JAR reste la propriété de root. La JVM peut lire le code sans l'écraser.
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --start-period=45s --interval=10s --timeout=5s --retries=6 \
  CMD wget -q -Y off -T 4 -O /dev/null "http://127.0.0.1:${PORT:-8080}/actuator/health/readiness" || exit 1
ENTRYPOINT ["java", "-jar", "/app.jar"]
