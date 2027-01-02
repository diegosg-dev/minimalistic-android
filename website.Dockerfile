# The website and its sign-up list, as one small server on port 8080.
# Build it from the repository's top folder: docker build -f website.Dockerfile .
# Addresses are kept in /app/data/signups.txt: mount a folder there that outlives the container.
FROM node:24-alpine
COPY server/server.mjs /server/server.mjs
COPY website /public
RUN mkdir -p /app/data && chown 1000:1000 /app/data
# the kept folder belongs to this user
USER 1000:1000
ENV PORT=8080
EXPOSE 8080
CMD ["node", "--max-old-space-size=64", "/server/server.mjs"]
