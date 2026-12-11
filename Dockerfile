FROM qclnexusrp.testbbh.com:4449/ubi9/openjdk-17:latest AS build

USER root

RUN groupadd --gid 1000 makrchatusergroup && useradd --uid 1000 --gid 1000 -m makrchatuser

COPY maker-chat-service-kdb.jar /app/app.jar

# Ensure /app exists and is writable for both local runs and OpenShift random UIDs
RUN mkdir -p /app && \
    chmod -R g+rwX /app

WORKDIR /app

EXPOSE 8081 8080 8443 9443 443

USER makrchatuser

ENV SPRING_PROFILES_ACTIVE=rd \
    JAVA_OPTS="--add-opens=java.base/java.nio=ALL-UNNAMED" \
    APP_PORT=8082
    
EXPOSE ${APP_PORT}

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar --server.port=$APP_PORT --spring.profiles.active=$SPRING_PROFILES_ACTIVE"]


