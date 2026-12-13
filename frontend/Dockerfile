# npm ci intentionally enforces package-lock.json;
# do not silently npm install.
FROM node:22.12.0-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build
FROM nginx:1.30.9-alpine
# Apply available Alpine security updates
RUN apk upgrade --no-cache
# Configure Nginx for non-root execution.
RUN sed -i \
        -e '/^[[:space:]]*user[[:space:]]/d' \
        -e '/^[[:space:]]*pid[[:space:]]/d' \
        /etc/nginx/nginx.conf \
    && sed -i '1i pid /tmp/nginx.pid;' /etc/nginx/nginx.conf \
    && mkdir -p /var/cache/nginx \
    && chown -R nginx:nginx /var/cache/nginx
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
USER nginx
EXPOSE 8080
ENTRYPOINT ["nginx"]
CMD ["-g", "daemon off;"]