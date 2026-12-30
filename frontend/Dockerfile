# syntax=docker/dockerfile:1
# MediCore web app: a production Next.js build served by Node.
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
# The web app forwards /api to the backend; inside Docker the backend is reached by its service name.
ARG BACKEND_URL=http://backend:8080
ENV BACKEND_URL=$BACKEND_URL
ENV NEXT_TELEMETRY_DISABLED=1
# The login page lists the demo accounts unless this is "false" (it is fixed when the app is built).
ARG NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS=true
ENV NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS=$NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS
# The default screen design: "register" (Register and seal) or "classic" (the first approved design).
ARG NEXT_PUBLIC_UI_THEME=register
ENV NEXT_PUBLIC_UI_THEME=$NEXT_PUBLIC_UI_THEME
RUN npm run build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 PORT=3000 HOSTNAME=0.0.0.0
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
EXPOSE 3000
# Runs as the image's ordinary "node" user, not root.
USER node
CMD ["node", "server.js"]
