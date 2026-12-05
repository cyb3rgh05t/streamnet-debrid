FROM node:24-alpine3.22

# Pinned to the Alpine release that still ships postgresql16-client: pg_dump must match the postgres:16 server,
# otherwise its custom-format backups cannot be restored with that server's pg_restore.
RUN apk add --no-cache tzdata postgresql16-client
ENV TZ=Europe/Berlin

WORKDIR /app
COPY backend-cloud/package.json backend-cloud/package-lock.json ./
RUN npm ci --omit=dev \
	&& mkdir -p /app/logs \
	&& chown 1000:1000 /app/logs
COPY backend-cloud/src ./src
COPY backend-cloud/scripts ./scripts
COPY backend-cloud/migrations ./migrations
COPY backend-cloud/public ./public

USER 1000:1000
EXPOSE 3000
CMD ["node", "src/server.js"]