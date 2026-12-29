FROM node:24-alpine AS build
WORKDIR /app
COPY package*.json ./
COPY .npmrc* ./
ARG NPM_REGISTRY=https://registry.npmmirror.com
RUN npm config set registry "$NPM_REGISTRY" \
    && npm ci
COPY . .
ARG APP_BUILD_VERSION=local
RUN npm run build \
    && node -e 'require("node:fs").writeFileSync("dist/build-info.json", JSON.stringify({buildVersion: process.env.APP_BUILD_VERSION}) + "\n")' \
    && find dist -name ".DS_Store" -delete && chmod -R a+rX dist

FROM nginx:1.27-alpine
RUN apk add --no-cache tzdata
ARG APP_BUILD_VERSION=local
ENV APP_BUILD_VERSION=${APP_BUILD_VERSION}
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
