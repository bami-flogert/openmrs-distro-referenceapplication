# syntax=docker/dockerfile:1.3

ARG OPENMRS_TAG=3.5.0
FROM openmrs/openmrs-reference-application-3-frontend:${OPENMRS_TAG}

COPY webhook-init.js /usr/share/nginx/html/webhook-init.js
COPY entrypoint.sh /usr/local/bin/webhook-entrypoint.sh
RUN sed -i 's/\r$//' /usr/local/bin/webhook-entrypoint.sh && \
    chmod +x /usr/local/bin/webhook-entrypoint.sh

CMD ["/usr/local/bin/webhook-entrypoint.sh"]
