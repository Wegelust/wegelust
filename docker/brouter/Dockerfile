FROM eclipse-temurin:25-jre

ARG BROUTER_VERSION=1.7.11
ARG BROUTER_SHA256=d90c0849020d93bec4e0c194f5904b65b768db7a1af72cac3390d9cde7b2693e

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/* \
    && curl -fsSL -o /tmp/brouter.zip "https://github.com/abrensch/brouter/releases/download/v${BROUTER_VERSION}/brouter-${BROUTER_VERSION}.zip" \
    && echo "${BROUTER_SHA256}  /tmp/brouter.zip" | sha256sum -c - \
    && unzip -q /tmp/brouter.zip -d /tmp \
    && mkdir -p /brouter/customprofiles /segments \
    && mv "/tmp/brouter-${BROUTER_VERSION}/brouter-${BROUTER_VERSION}-all.jar" /brouter/brouter.jar \
    && mv "/tmp/brouter-${BROUTER_VERSION}/profiles2" /brouter/profiles2 \
    && rm -rf /tmp/brouter* \
    && useradd --system brouter \
    && chown -R brouter /brouter/customprofiles

COPY wegelust-mtb.brf /brouter/profiles2/

USER brouter
WORKDIR /brouter
EXPOSE 17777

# RouteServer <segmentdir> <profiledir> <customprofiledir> <port> <maxthreads>
# One thread more than Wegelust uses (Brouter.MAX_PARALLELISM): with another connection, such as a health check, BRouter
# would otherwise end the oldest calculation.
CMD ["java", "-Xmx1g", "-DmaxRunningTime=60", "-cp", "brouter.jar", "btools.server.RouteServer", "/segments", "profiles2", "customprofiles", "17777", "5"]
