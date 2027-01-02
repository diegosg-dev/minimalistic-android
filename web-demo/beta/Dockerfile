FROM node:24-alpine
WORKDIR /app
COPY server.mjs ./
COPY public ./public
RUN mkdir -p /data && chown 1000:1000 /data
USER 1000:1000
EXPOSE 8080
ENV PORT=8080 DATA_DIR=/data PUBLIC_DIR=/app/public
CMD ["node", "--max-old-space-size=128", "server.mjs"]
