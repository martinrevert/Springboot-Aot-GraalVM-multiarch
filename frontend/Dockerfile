FROM nginx:1.27-alpine

ARG SITE_DIR=site/.kobweb/site

ENV BACKEND_UPSTREAM=http://movie-notifier:10000
ENV ADMIN_API_TOKEN=""
ENV NGINX_ENVSUBST_FILTER=^(BACKEND_UPSTREAM|ADMIN_API_TOKEN)$

COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY ${SITE_DIR} /usr/share/nginx/html
RUN find /usr/share/nginx/html -type f -name '*.html' -exec \
  sed -i 's|</head>|<meta name="mn-api-base" content=""></head>|' {} +

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1/web-health >/dev/null 2>&1 || exit 1
