# syntax=docker/dockerfile:1
# Angular app: build with Node, serve the static files with nginx.
# nginx also proxies /api/** to the API Gateway, so the browser talks to one origin.

# ---- build ----
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npx ng build --configuration production

# ---- serve ----
FROM nginx:1.30-alpine
# Pick up Alpine security fixes released after the base image was built.
RUN apk upgrade --no-cache
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/secureflow-ui/browser /usr/share/nginx/html
EXPOSE 80
HEALTHCHECK --interval=10s --timeout=3s --retries=3     CMD wget -qO- http://127.0.0.1/ > /dev/null || exit 1
