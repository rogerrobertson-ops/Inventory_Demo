# Inventory Service

[![CI](https://github.com/rogerrobertson-ops/Inventory_Demo/actions/workflows/ci.yml/badge.svg)](https://github.com/rogerrobertson-ops/Inventory_Demo/actions/workflows/ci.yml)

A Spring Boot REST API for managing products and stock levels, built to be delivered through an AWS pipeline:
GitHub → CodePipeline → CodeBuild → Amazon ECR → ECS Fargate.

Stock on hand is never edited directly. Every change is a **stock movement** (receipt, shipment or adjustment),
so each product has a full ledger showing how it got to its current quantity.

**Stack:** Java 21 · Spring Boot 4 · Spring Data JPA · Flyway · PostgreSQL (H2 for local runs and tests) ·
Spring Boot Actuator + Prometheus metrics · Docker · GitHub Actions · AWS CodeBuild, ECR and ECS Fargate

## Features

- Product catalogue with create, read, update, delete, search and paging
- Stock ledger: receipts, shipments and signed adjustments, each with an optional reference such as a PO number
- Business rules enforced in one place: stock can't go negative, SKUs are unique and fixed once created
- Low-stock report: products at or below their reorder level
- Optimistic locking, so two simultaneous stock updates can't overwrite each other
- Errors returned as [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) `application/problem+json`, with per-field validation messages
- Schema managed by versioned Flyway migrations, with database constraints backing the Java rules
- Liveness and readiness probes plus a Prometheus metrics endpoint
- Container runs as a non-root user; image built in a multi-stage Dockerfile

## Run it

You need Java 21. The Maven wrapper downloads Maven for you.

```bash
./mvnw spring-boot:run
```

The API starts on <http://localhost:8080> with an in-memory database and six demo products.

To run against PostgreSQL in containers, as it runs in AWS:

```bash
docker compose up --build
```

### Try it

```bash
# List products
curl -s localhost:8080/api/products | jq

# Create a product with 25 units of opening stock
curl -s -X POST localhost:8080/api/products \
  -H 'Content-Type: application/json' \
  -d '{"sku":"CRATE-01","name":"Plastic crate","unitPrice":12.50,"initialQuantity":25,"reorderLevel":10}' | jq

# Ship 18 units against an order (use the id returned above)
curl -s -X POST localhost:8080/api/products/7/movements \
  -H 'Content-Type: application/json' \
  -d '{"type":"SHIPMENT","quantity":18,"reference":"SO-1001"}' | jq

# Now at 7 units, below its reorder level of 10
curl -s localhost:8080/api/products/low-stock | jq

# Try to ship more than is on hand: 409 Conflict
curl -s -X POST localhost:8080/api/products/7/movements \
  -H 'Content-Type: application/json' \
  -d '{"type":"SHIPMENT","quantity":50}' | jq
```

## API

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/api/products?search=&page=0&size=20` | List products, optionally filtered by name or SKU |
| `GET` | `/api/products/{id}` | One product |
| `POST` | `/api/products` | Create a product (`201` with a `Location` header) |
| `PUT` | `/api/products/{id}` | Update name, description, price and reorder level |
| `DELETE` | `/api/products/{id}` | Delete a product and its ledger |
| `GET` | `/api/products/low-stock` | Products at or below their reorder level |
| `POST` | `/api/products/{id}/movements` | Record a receipt, shipment or adjustment |
| `GET` | `/api/products/{id}/movements` | The product's stock ledger, newest first |
| `GET` | `/actuator/health` | Health, with `/liveness` and `/readiness` probes |
| `GET` | `/actuator/prometheus` | Metrics in Prometheus format |

**Stock movement rules**

| Type | `quantity` | Effect |
|------|-----------|--------|
| `RECEIPT` | positive | adds stock |
| `SHIPMENT` | positive | removes stock; rejected with `409` if it would go below zero |
| `ADJUSTMENT` | positive or negative, not zero | corrects stock after a count, damage or loss |

**Errors** all use the same shape:

```json
{
  "type": "about:blank",
  "title": "Insufficient stock",
  "status": 409,
  "detail": "Not enough stock for CRATE-01: 7 available, 50 requested",
  "instance": "/api/products/7/movements",
  "sku": "CRATE-01",
  "available": 7,
  "requested": 50
}
```

## Design notes

- **Ledger, not a counter.** `quantity_on_hand` is a cached total; `stock_movement` rows are the record of
  what happened. Each movement stores the quantity after it was applied, so the ledger can be audited line by line.
- **Rules live in the domain.** `MovementType` decides what a quantity means and `Product.applyMovement`
  refuses to go negative. The database repeats the important rules as `CHECK` constraints as a backstop.
- **Concurrency.** `Product` carries a `@Version` column. If two requests ship the same product at once,
  one wins and the other gets `409 Concurrent update` instead of a silently wrong stock level.
- **Schema ownership.** Flyway owns the schema (`src/main/resources/db/migration`); Hibernate is set to
  never alter it. The same migration runs on H2 (in PostgreSQL mode) and PostgreSQL.
- **Layers.** `web` (controller, DTOs, error mapping) → `service` (transactions, use cases) →
  `domain` (entities and rules) → `repository` (Spring Data). Entities never leave the service layer.

## Tests

```bash
./mvnw verify
```

- `ProductTest`, `MovementTypeTest`: domain rules, no Spring
- `InventoryServiceTest`: service behaviour with Mockito
- `ProductApiIntegrationTest`: the full HTTP API against the real Flyway schema, covering validation,
  conflicts, the stock ledger, search, delete and the health endpoint

GitHub Actions runs the tests on every push and pull request, then builds the Docker image, starts it
and checks it answers and isn't running as root.

## Delivery to AWS

```mermaid
flowchart LR
    GH[GitHub<br/>main branch] -->|CodeConnections| CP[CodePipeline]
    CP --> CB[CodeBuild<br/>buildspec.yml]
    CB -->|docker push :commit-sha| ECR[(Amazon ECR)]
    CB -->|imagedefinitions.json| DEP[ECS deploy action]
    DEP --> ECS[ECS Fargate service<br/>rolling update + circuit breaker]
    ECR --> ECS
    ECS --> CW[CloudWatch Logs]
```

`deploy/aws/setup-aws-cicd.sh` creates the whole pipeline with the AWS CLI: ECR repository with scan-on-push
and a lifecycle policy, artifact bucket with public access blocked, least-privilege IAM roles scoped to these
resources, the ECS cluster, task definition and service, the CodeBuild project and the pipeline. It is safe to
re-run.

```bash
./deploy/aws/setup-aws-cicd.sh arn:aws:codeconnections:us-east-2:<account-id>:connection/<id>
```

Each build tags the image with the commit SHA and deploys that tag, so every running task can be traced to a
commit. The script runs the service in the default VPC with a public IP and no load balancer to keep the demo
cheap; a production setup would add an Application Load Balancer, private subnets, and Amazon RDS for PostgreSQL
with credentials from Secrets Manager.

## Configuration

| Variable | Default | Purpose |
|----------|---------|---------|
| `SPRING_DATASOURCE_URL` | in-memory H2 | JDBC URL, e.g. `jdbc:postgresql://host:5432/inventory` |
| `SPRING_DATASOURCE_USERNAME` / `_PASSWORD` | `sa` / empty | Database credentials |
| `INVENTORY_DEMO_DATA_ENABLED` | `true` | Seed demo products into an empty database |
| `SERVER_PORT` | `8080` | HTTP port |

## Project layout

```
src/main/java/io/github/rogerrobertson/inventory/
├── domain/        Product, StockMovement, MovementType and domain exceptions
├── repository/    Spring Data JPA repositories
├── service/       InventoryService: transactions and use cases
├── web/           REST controller, request/response records, problem+json error mapping
└── config/        Demo data loader
src/main/resources/db/migration/   Flyway migrations
deploy/aws/                        AWS CLI pipeline setup
buildspec.yml                      CodeBuild build
Dockerfile                         Multi-stage, non-root image
docker-compose.yml                 API + PostgreSQL
```

## License

[MIT](LICENSE)
