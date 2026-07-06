FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY .mvn ./.mvn
RUN mvn -q -Dmaven.test.skip=true dependency:go-offline
COPY src/main ./src/main
RUN mvn -q -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
ARG APP_BUILD_VERSION=local
ENV APP_BUILD_VERSION=${APP_BUILD_VERSION}
RUN apk add --no-cache su-exec \
    && addgroup -S app \
    && adduser -S app -G app
COPY --from=build /app/target/*.jar app.jar
COPY docker-entrypoint.sh /app/docker-entrypoint.sh
RUN mkdir -p /app/uploads && chown -R app:app /app
RUN chmod +x /app/docker-entrypoint.sh
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
