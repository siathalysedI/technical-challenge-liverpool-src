# Imagen del panel de operación: React estático servido por nginx.

FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html vite.config.ts tsconfig.json ./
COPY src ./src

# Vite fija VITE_API_BASE al construir, no en runtime: va dentro del bundle. El
# pipeline pasa por build-arg la URL del servicio desplegado; este valor por defecto
# es para levantar la imagen a mano contra el backend local.
ARG VITE_API_BASE=http://localhost:8080
ENV VITE_API_BASE=$VITE_API_BASE
RUN npm run build

FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/ /usr/share/nginx/html/
# shortcut: el conf fija 8080, que es el PORT que asigna Cloud Run por defecto.
# Si el servicio se configura con otro puerto, hay que sustituir el valor al arrancar.
EXPOSE 8080
