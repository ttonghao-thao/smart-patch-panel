FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY .mvn ./.mvn
RUN mvn -q -Dmaven.test.skip=true dependency:go-offline
COPY src/main ./src/main
RUN mvn -q -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-noble
WORKDIR /app
# Match the existing Alpine app identity on persisted uploads and logs.
RUN command -v wget && command -v setpriv \
    && test -s /etc/ssl/certs/ca-certificates.crt \
    && test -f /usr/share/zoneinfo/Asia/Shanghai \
    && groupadd --system --gid 101 app \
    && useradd --system --uid 100 --gid app --home-dir /app --shell /usr/sbin/nologin app
COPY docker-entrypoint.sh /app/docker-entrypoint.sh
RUN sed -i 's/\r$//' /app/docker-entrypoint.sh \
    && chmod 0755 /app/docker-entrypoint.sh \
    && mkdir -p /app/uploads \
    && chown app:app /app /app/uploads
COPY --from=build --chown=app:app /app/target/*.jar app.jar
ARG APP_BUILD_VERSION=local
ENV APP_BUILD_VERSION=${APP_BUILD_VERSION}
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
