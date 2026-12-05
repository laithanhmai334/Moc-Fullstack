FROM node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
ENV API_INTERNAL_URL=http://backend:8080
ARG CATALOG_IMAGE_CLOUD
ARG CATALOG_IMAGE_RELEASE=r1
ARG NEXT_PUBLIC_MOC_FACEBOOK_URL
ARG NEXT_PUBLIC_MOC_ZALO_URL
ARG NEXT_PUBLIC_MOC_MESSENGER_URL
ARG NEXT_PUBLIC_MOC_PHONE
ARG NEXT_PUBLIC_MOC_DMCA_URL
RUN npm run build
FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY --from=build --chown=node:node /app/package*.json ./
COPY --from=build --chown=node:node /app/node_modules ./node_modules
COPY --from=build --chown=node:node /app/.next ./.next
COPY --from=build --chown=node:node /app/public ./public
COPY --from=build --chown=node:node /app/next.config.ts ./next.config.ts
USER node
EXPOSE 3000
CMD ["npm","start"]
