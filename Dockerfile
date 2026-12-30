# The web emulator (knes-web) as a static site behind Caddy.
#   docker build -t knes-web . && docker run --rm -p 8080:8080 knes-web

FROM --platform=$BUILDPLATFORM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
# On demand: only knes-web and the core are configured, so the desktop toolkits the
# other modules use are never downloaded.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew :knes-web:site --no-daemon --console=plain -Dorg.gradle.configureondemand=true

FROM caddy:2-alpine
COPY knes-web/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /src/knes-web/build/site /srv
# Once here instead of for every visitor: the machine it runs on is a small one.
RUN find /srv -type f \( -name '*.js' -o -name '*.css' -o -name '*.html' -o -name '*.svg' -o -name '*.txt' -o -name '*.md' \) -exec gzip -k9 {} +
USER 1000:1000
ENV PORT=8080
EXPOSE 8080
