#!/bin/bash

set -Eeuo pipefail

APP_DIR="/home/ec2-user/E-commerce-microservices"
COMPOSE_FILE="docker-compose.aws.yml"

echo "Starting E-commerce deployment..."

cd "$APP_DIR"

# CI supplies immutable commit-SHA tags. Service-specific defaults remain available
# for a manual deployment when a tag is not supplied.
export ORDER_IMAGE_TAG="${ORDER_IMAGE_TAG:-latest}"
export PAYMENT_IMAGE_TAG="${PAYMENT_IMAGE_TAG:-latest}"
export PRODUCT_IMAGE_TAG="${PRODUCT_IMAGE_TAG:-hardening-20261222}"
export INVENTORY_IMAGE_TAG="${INVENTORY_IMAGE_TAG:-hardening-20261222}"

echo "Product Service image tag: $PRODUCT_IMAGE_TAG"
echo "Inventory Service image tag: $INVENTORY_IMAGE_TAG"
echo "Order Service image tag: $ORDER_IMAGE_TAG"
echo "Payment Service image tag: $PAYMENT_IMAGE_TAG"

# Ensure the EC2 environment configuration exists.
if [ ! -f .env ]; then
    echo "ERROR: .env file not found."
    exit 1
fi

# Pull the latest application images from GHCR.
echo "Pulling latest Docker images..."
docker compose --env-file .env -f "$COMPOSE_FILE" pull

# Recreate services where image/configuration changes require it.
echo "Starting updated containers..."
docker compose --env-file .env -f "$COMPOSE_FILE" up -d --remove-orphans

# Wait for all four Spring Boot services to become healthy.
check_health() {
    local service="$1"
    local port="$2"
    local attempts=60

    echo "Checking $service health..."

    for ((i=1; i<=attempts; i++)); do
        response=$(curl -fsS --max-time 3 \
            "http://127.0.0.1:${port}/actuator/health" 2>/dev/null || true)

        if echo "$response" | grep -q '"status"[[:space:]]*:[[:space:]]*"UP"'; then
            echo "$service is UP."
            return 0
        fi

        sleep 5
    done

    echo "ERROR: $service did not become healthy."
    docker compose --env-file .env -f "$COMPOSE_FILE" ps
    return 1
}

check_health "Product Service" 18081
check_health "Inventory Service" 18082
check_health "Order Service" 18083
check_health "Payment Service" 18084

echo "All services deployed and healthy."
