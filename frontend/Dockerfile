ARG NODE_IMAGE=af.cds.bns:5003/node:24

FROM ${NODE_IMAGE} AS build
ARG NPM_REGISTRY=https://af.cds.bns/artifactory/api/npm/virtual-npm-bns/
WORKDIR /app
ENV NODE_EXTRA_CA_CERTS=/etc/ssl/certs/ca-certificates.crt
COPY package.json package-lock.json ./
RUN npm ci --registry="$NPM_REGISTRY" --no-audit --no-fund
COPY . .
RUN npm run build

FROM ${NODE_IMAGE} AS runtime
ARG AUDIT_BACKEND_URL=https://npetapp-ist-poc-log-audit-producer.use4-tenant1.nonp.atlas.bns
WORKDIR /app
ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=8080 \
    AUDIT_BACKEND_URL=${AUDIT_BACKEND_URL} \
    NODE_EXTRA_CA_CERTS=/etc/ssl/certs/ca-certificates.crt
COPY --chown=1000:1000 server.mjs ./
COPY --chown=1000:1000 --from=build /app/dist/audit-query/browser/ ./dist/audit-query/browser/
USER 1000:1000
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=5s \
    CMD ["node", "-e", "fetch('http://127.0.0.1:' + process.env.PORT + '/health').then(r => { if (!r.ok) process.exitCode = 1 }, () => { process.exitCode = 1 })"]
CMD ["node", "server.mjs"]
