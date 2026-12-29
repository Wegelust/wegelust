# Only for development. The image of the application contains osmium as well.
FROM debian:trixie-slim
RUN apt-get update && apt-get install -y --no-install-recommends osmium-tool && rm -rf /var/lib/apt/lists/*
WORKDIR /places
ENTRYPOINT ["osmium"]
