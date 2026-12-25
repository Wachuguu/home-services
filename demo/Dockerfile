# The demo for friends: website, server and a throw-away database in one container. Never used for the real service.
# Build from the main folder: docker build -f demo/Dockerfile -t zeidi-demo .

# ---- the website
FROM debian:12-slim AS website
RUN apt-get update -qq && apt-get install -y -qq --no-install-recommends ca-certificates curl git unzip xz-utils nodejs >/dev/null
RUN git clone -q --depth 1 -b 3.47.0 https://github.com/flutter/flutter.git /flutter && git config --global --add safe.directory '*'
ENV PATH=/flutter/bin:$PATH CI=true
RUN flutter config --no-analytics >/dev/null && flutter precache --web --no-android --no-ios --no-linux >/dev/null
WORKDIR /src
COPY tasker-frontend/pubspec.yaml tasker-frontend/pubspec.lock tasker-frontend/
RUN cd tasker-frontend && flutter pub get --enforce-lockfile >/dev/null
COPY scripts scripts
COPY tasker-frontend tasker-frontend
RUN scripts/build-demo.sh website

# ---- the server
FROM maven:3.9-eclipse-temurin-21-alpine AS server
WORKDIR /src
COPY tasker-backend/pom.xml .
COPY tasker-backend/src src
# A download that hangs is given up after 2 minutes. What has arrived is kept for the next try.
RUN for try in 1 2 3 4; do \
      mvn -B -ntp -q -Pdemo package -DskipTests -Daether.connector.requestTimeout=120000 -Daether.connector.connectTimeout=10000 && exit 0; \
    done; exit 1

# ---- both, with the database
FROM postgis/postgis:16-3.4-alpine
COPY --from=eclipse-temurin:21-jre-alpine /opt/java/openjdk /opt/java
ENV PATH=/opt/java/bin:$PATH LC_ALL=C.UTF-8 PORT=10000
RUN mkdir -p /app/server && chown -R postgres:postgres /app
COPY --from=website /src/tasker-frontend/build/web /app/web
COPY --from=server --chown=postgres:postgres /src/target/demo.jar /tmp/demo.jar
COPY demo/prepare.sh demo/start.sh /app/
USER postgres
RUN /app/prepare.sh && rm /tmp/demo.jar
# For a free computer with 512 MB: a small heap, one simple garbage collector, few helper threads.
ENV JAVA_OPTS="-Xmx160m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=160m -XX:-UsePerfData"
EXPOSE 10000
ENTRYPOINT ["/app/start.sh"]
