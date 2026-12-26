FROM prom/prometheus:v3.5.0
COPY prometheus.yml alerts.yml alerts.test.yml /etc/prometheus/
WORKDIR /etc/prometheus
RUN /bin/promtool test rules alerts.test.yml
WORKDIR /prometheus
