# CI-verified QA container recipe for Cucumber Explorer.
#
# Build after CI passes:
#   ./gradlew :examples:test :examples:explorerDist
#   docker build -f examples/Dockerfile -t cucumber-explorer-examples:local examples
#
# Run:
#   docker run --rm -p 8080:8080 -p 8095:8095 \
#     -e EXPLORER_BIND_HOST=0.0.0.0 \
#     -e EXPLORER_ALLOWED_HOSTS=localhost:8080,127.0.0.1:8080 \
#     -e PORTAL_BIND_HOST=0.0.0.0 \
#     cucumber-explorer-examples:local

FROM eclipse-temurin:25-jre-alpine

WORKDIR /app

COPY build/explorer-dist/lib /app/lib
COPY build/explorer-dist/classes /app/classes

ENV EXPLORER_BIND_HOST=0.0.0.0 \
    EXPLORER_PORT=8080 \
    PORTAL_BIND_HOST=0.0.0.0 \
    PORTAL_PORT=8095

EXPOSE 8080 8095

USER 10001:10001

ENTRYPOINT ["java", "-cp", "/app/classes:/app/lib/*", "explorer.examples.ExplorerMain"]
