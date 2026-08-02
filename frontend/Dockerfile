FROM node:20-alpine AS build
WORKDIR /app
COPY package*.json ./
COPY .npmrc* ./
ARG NPM_REGISTRY=https://registry.npmmirror.com
RUN npm config set registry ${NPM_REGISTRY} \
    && npm ci
COPY . .
ARG VITE_GIS_TILE_URL=
ENV VITE_GIS_TILE_URL=${VITE_GIS_TILE_URL}
RUN npm run build

FROM nginx:1.27-alpine
ARG APP_BUILD_VERSION=local
ENV APP_BUILD_VERSION=${APP_BUILD_VERSION}
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
RUN apk add --no-cache tzdata \
    && find /usr/share/nginx/html -name ".DS_Store" -delete \
    && chmod -R a+rX /usr/share/nginx/html \
    && printf '{ "buildVersion": "%s" }\n' "$APP_BUILD_VERSION" > /usr/share/nginx/html/build-info.json
EXPOSE 80
