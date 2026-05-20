#!/bin/sh
set -e

# Substitute webhook env vars into the interceptor script
if [ -f "/usr/share/nginx/html/webhook-init.js" ]; then
  envsubst '${APPOINTMENT_WEBHOOK_URL} ${APPOINTMENT_ORGANIZATION_KEY}' \
    < "/usr/share/nginx/html/webhook-init.js" > /tmp/webhook-init.js
  mv /tmp/webhook-init.js "/usr/share/nginx/html/webhook-init.js"
fi

# Inject the script tag into the SPA's index.html before </head>
if [ -f "/usr/share/nginx/html/index.html" ] && [ -f "/usr/share/nginx/html/webhook-init.js" ]; then
  sed -i 's|</head>|<script src="/openmrs/spa/webhook-init.js"></script></head>|' \
    "/usr/share/nginx/html/index.html"
fi

# Hand off to the original OpenMRS startup script
exec /usr/local/bin/startup.sh
