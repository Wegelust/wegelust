# The jar is the same for every platform, so this never has to be emulated.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -q dependency:go-offline
COPY src src
ARG COMMIT_ID=
ARG COMMIT_TIME=
RUN ./mvnw -q package -DskipTests "-Dcommit.id=$COMMIT_ID" "-Dcommit.time=$COMMIT_TIME"

FROM eclipse-temurin:25-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends osmium-tool \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system wegelust \
    && install -d -o wegelust /places
ENV WEGELUST_PLACES_DIRECTORY=/places
USER wegelust
COPY --from=build /build/target/wegelust-*.jar /app/wegelust.jar
EXPOSE 8080
CMD ["java", "-jar", "/app/wegelust.jar"]
