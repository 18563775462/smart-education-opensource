# Build context: deploy/education/staging, containing ONLY frontend-dist/ and nginx.conf.
# Static assets are built on the host from apps/web-ele; no Node/.env/source enters this image.
ARG NGINX_IMAGE=nginx:1.30.6-alpine@sha256:47928bf67eb62a1863cb08d9ecb52d3e704304ba614eaee17884204677702951
FROM ${NGINX_IMAGE}

LABEL org.opencontainers.image.title="Education Element Plus frontend"

COPY --chown=0:0 nginx.conf /etc/nginx/nginx.conf
COPY --chown=0:0 frontend-dist/ /usr/share/nginx/html/

# Bypass the official image's root-oriented configuration-mutating entrypoint.
# UID/GID 101 is the nginx account in the pinned official Alpine image.
USER 101:101
EXPOSE 8080
STOPSIGNAL SIGQUIT
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
ENTRYPOINT ["nginx"]
CMD ["-g", "daemon off;"]
