# AWS Monitoring Host

## Purpose

This guide prepares a separate EC2 host for Prometheus and Grafana. The
application EC2 instance remains responsible for Product, Inventory, Order,
Payment and their databases. Prometheus reaches the application host through
private VPC networking on management ports `18081`–`18084`.

The dashboard is public only through Nginx and HTTPS. Prometheus and Grafana
container ports remain bound to the monitoring host's loopback interface.

## Infrastructure concepts

- **VPC:** the private AWS network containing both EC2 instances.
- **Private IP:** the application host address used by Prometheus.
- **Security group:** the stateful firewall that allows the monitoring security
  group to reach only ports `18081`–`18084` on the application host.
- **Nginx:** the public reverse proxy on the monitoring host. It forwards the
  HTTPS Grafana hostname to `127.0.0.1:3000`.
- **DNS:** the hostname, for example `grafana.dev7923.xyz`, pointing to the
  monitoring host's public address.

## Monitoring host configuration

Create an `.env` file on the monitoring host. Do not commit it:

```dotenv
APPLICATION_EC2_PRIVATE_IP=10.0.1.46
GRAFANA_DOMAIN=grafana.dev7923.xyz
GRAFANA_ROOT_URL=https://grafana.dev7923.xyz/
GRAFANA_ADMIN_USER=admin
GRAFANA_ADMIN_PASSWORD=<strong-password>
PROMETHEUS_RETENTION=14d
```

The `APPLICATION_EC2_PRIVATE_IP` value must be replaced with the application
host's actual private IP. Docker Compose maps that IP to the stable hostname
`application-host` inside the Prometheus container.

## Start the monitoring stack

Run from the repository root on the monitoring host:

```bash
docker compose --env-file .env \
  -f docker-compose.monitoring.aws.yml up -d
```

The Compose file starts:

- Prometheus on `127.0.0.1:9090`;
- Grafana on `127.0.0.1:3000`;
- the existing alert rules;
- the existing eight-panel dashboard;
- persistent Prometheus and Grafana volumes.

## Verification before Nginx

From the monitoring host:

```bash
curl -s http://127.0.0.1:9090/api/v1/targets | \
  jq -r '.data.activeTargets[] | [.labels.job, .scrapeUrl, .health] | @tsv'

curl -s http://127.0.0.1:3000/api/health | jq
```

All four Prometheus targets must report `up`. If a target is down, check the
application security-group rule and confirm that `MANAGEMENT_BIND_ADDRESS` on
the application host points to its private interface.

## Public HTTPS layer

Do not expose ports `3000` or `9090` publicly. Configure Nginx to proxy:

```text
https://grafana.dev7923.xyz/  ->  http://127.0.0.1:3000/
```

The Nginx host must redirect HTTP to HTTPS and forward Grafana Live WebSocket
traffic. Restrict inbound TCP 443 to your public IP initially; widen it only
after Grafana authentication and access policies are reviewed.

## Rollback

Stop only the monitoring stack:

```bash
docker compose --env-file .env \
  -f docker-compose.monitoring.aws.yml down
```

Do not use `-v`; the monitoring volumes contain Prometheus history and Grafana
state.
