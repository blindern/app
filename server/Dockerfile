FROM node:26-alpine
WORKDIR /app
COPY package.json ./
COPY src src
USER node
ENV HOST=0.0.0.0 PORT=8000 TEST_CLOCK=off
CMD ["node", "src/index.ts"]
