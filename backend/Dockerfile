FROM node:24-alpine
RUN apk add --no-cache su-exec
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev
COPY db ./db
COPY src ./src
COPY admin ./admin
COPY scripts/migrate.js scripts/create-admin.js ./scripts/
COPY docker-entrypoint.sh /usr/local/bin/
RUN chmod +x /usr/local/bin/docker-entrypoint.sh && mkdir uploads && chown node:node uploads
ENV NODE_ENV=production
EXPOSE 3000
HEALTHCHECK --start-period=30s CMD wget -qO- http://127.0.0.1:${PORT:-3000}/health || exit 1
ENTRYPOINT ["docker-entrypoint.sh"]
CMD ["node", "src/server.js"]
