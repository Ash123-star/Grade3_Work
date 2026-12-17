FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
ENV MAVEN_OPTS="-Xms32m -Xmx256m -XX:+UseSerialGC -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=64m -XX:ActiveProcessorCount=2"
COPY server/pom.xml server/pom.xml
COPY server/src server/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -f server/pom.xml -DskipTests package

FROM alpine:3.22 AS parser-sandbox
RUN apk add --no-cache build-base linux-headers
COPY deploy/parser/sandbox.c /src/sandbox.c
COPY deploy/parser/sandbox-test.c /src/sandbox-test.c
RUN cc -O2 -Wall -Wextra -Werror /src/sandbox.c -o /parser-sandbox \
    && cc -O2 -Wall -Wextra -Werror /src/sandbox-test.c -o /sandbox-test \
    && /parser-sandbox /sandbox-test

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache libreoffice-writer libreoffice-draw font-noto-cjk fontconfig
RUN addgroup -S workpanel && adduser -S -G workpanel workpanel
WORKDIR /app
COPY --from=parser-sandbox --chmod=0555 /parser-sandbox /usr/local/bin/workpanel-parser-sandbox
COPY --from=build --chown=workpanel:workpanel /build/server/target/collaboration-server-1.0.0.jar app.jar
USER workpanel
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
