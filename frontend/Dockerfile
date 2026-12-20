# Etapa 1: compilación. Los datos de Azure son públicos y quedan dentro del JavaScript.
FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_AZURE_AUTHORITY
ARG VITE_AZURE_CLIENT_ID
RUN test -n "$VITE_AZURE_AUTHORITY" && test -n "$VITE_AZURE_CLIENT_ID" && npm run build

# Etapa 2: archivos estáticos en nginx
FROM nginx:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist /usr/share/nginx/html/app
EXPOSE 80
