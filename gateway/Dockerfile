FROM nginxinc/nginx-unprivileged:1.29-alpine
# Finds the DNS server of Docker or Kubernetes for the setting "resolver"
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    SERVICE_URL=http://waymate-service:8781 \
    NOTIFICATION_URL=http://notification-service:8784
COPY default.conf.template /etc/nginx/templates/default.conf.template
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s CMD wget -q -O /dev/null http://127.0.0.1:8080/gateway/health || exit 1
