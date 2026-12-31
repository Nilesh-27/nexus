## NEXUS — Enterprise Order & Logistics Management Platform

> A backend-first engineering project for designing, building, testing, and operating a reliable order and logistics platform.

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring%20Boot](https://img.shields.io/badge/Spring%20Boot-4.2.0-brightgreen)
![Build](https://img.shields.io/badge/Build-Maven-blue)
![Database](https://img.shields.io/badge/Database-PostgreSQL-316192)
![Status](https://img.shields.io/badge/Status-In%20Development-yellow)

NEXUS is a portfolio-grade backend project inspired by systems used in e-commerce, logistics, and manufacturing. It focuses on sound backend engineering: clear domain boundaries, reliable data handling, secure APIs, automated testing, observability, and repeatable deployment.

The first release is a **modular monolith**. Kafka, Redis, Kubernetes, and Terraform will be introduced when real use cases justify them—not merely to increase the technology lists.

## Project goals

- Design REST APIs with clear contracts and appropriate HTTP semantics.
- Build maintainable Java applications using Spring Boot.
- Model business domains and relational data.
- Handle validation, errors, transactions, and concurrency safely.
- Write unit, integration, and API-level tests.
- Secure APIs using established authentication and authorization standards.
- Package and run services consistently with containers.
- Automate builds, tests, and deployments through CI/CD.
- Monitor application health and investigate failures.
- Explain architectural decisions and trade-offs.

## Problem statement

A growing business receives orders from multiple customers and fulfils them using one or more warehouses. The system must coordinate product information, stock availability, order processing, payment status, and shipment updates.

Important business rules include:

- A product SKU must be unique.
- Product prices and quantities cannot be negative.
- An order cannot reserve more stock than is available.
- Invalid state transitions must be rejected.
- Failed operations must not leave partially updated business data.
- Repeated client requests must be handled deliberately and safely.

## Planned capabilities

### Initial release

- Product catalogue: create, retrieve, update, and delete products.
- Product validation: unique SKU, valid price, and non-negative quantity.
- Consistent API error responses.
- PostgreSQL persistence.
- Automated tests for business rules and HTTP endpoints.
- API documentation.

### Later releases

- Customer accounts and authentication.
- Order creation and order lifecycle management.
- Inventory reservation and release.
- Payment workflow simulation (no real payment processing).
- Shipment creation and tracking.
- Asynchronous domain events.
- Operational metrics, health checks, and structured logging.

## Architecture

### Initial architecture: modular monolith

The first version runs as one deployable application with clear internal module boundaries.

```text
Client / API Consumer
        |
        | HTTP + JSON
        v
Spring Boot Application
        |
        +-- Product Module
        |      +-- API / Controller
        |      +-- Application Service
        |      +-- Domain Model
        |      +-- Persistence Adapter
        |
        +-- Customer Module       (planned)
        +-- Order Module          (planned)
        +-- Inventory Module      (planned)
        +-- Shipment Module       (planned)
        |
        v
PostgreSQL
```

Controllers handle HTTP concerns, the application/domain layer enforces business rules, and the persistence layer handles database access. Controllers should not contain business workflows or direct database logic.

Redis, Kafka, Kubernetes, Terraform, and AWS will be introduced in later stages where justified by measurable requirements. Microservices are not the starting point; any extraction will need a concrete reason such as independent scaling, ownership, or deployment needs.

## Technology stack

| Area | Planned technology | Purpose |
|---|---|---|
| Language | Java 21 LTS | Primary application language |
| Backend framework | Spring Boot 4.2.0 | Application runtime and configuration |
| Build | Maven Wrapper | Reproducible builds |
| API | REST / JSON | Client-server communication |
| Validation | Jakarta Bean Validation | Validate incoming data |
| Database | PostgreSQL | Relational persistence |
| Data access | Spring Data JPA | Persistence abstraction |
| Testing | JUnit 5, Mockito | Unit and application tests |
| Integration testing | Testcontainers | Test against real dependencies |
| API documentation | OpenAPI | Document API contracts |
| Version control | Git and GitHub | Source history and collaboration |
| Containers | Docker | Consistent runtime environments |
| CI/CD | GitHub Actions | Automated build and test workflow |
| Caching | Redis (planned) | Caching where useful |
| Messaging | Apache Kafka (planned) | Asynchronous event processing |
| Orchestration | Kubernetes (planned) | Container orchestration |
| Infrastructure as Code | Terraform (planned) | Reproducible infrastructure |
| Cloud | AWS (planned) | Cloud deployment |
| Observability | Actuator, Micrometer, Prometheus, Grafana (planned) | Health, metrics, and monitoring |

**Version policy:** Java 21 is the selected LTS baseline. We will use a stable Spring Boot 4.2.0 patch that supports Java 21 and verify dependency compatibility when generating/upgrading the application. Versions are pinned in the build file, not assumed from this overview.

## Repository structure

The structure will evolve as modules are added. The initial Product module will follow clear separation of concerns.

```text
nexus/
├── src/
│   ├── main/
│   │   ├── java/com/nexus/api/
│   │   │   ├── NexusApiApplication.java
│   │   │   ├── common/
│   │   │   │   ├── exception/
│   │   │   │   └── response/
│   │   │   └── product/
│   │   │       ├── controller/
│   │   │       ├── dto/
│   │   │       ├── entity/
│   │   │       ├── repository/
│   │   │       └── service/
│   │   └── resources/application.yml
│   └── test/java/com/nexus/api/
├── .github/workflows/
├── .gitignore
├── mvnw
├── mvnw.cmd
├── pom.xml
└── README.md
```

Create packages when they are needed; avoid empty placeholder modules.

## Getting started

### Prerequisites

- Java Development Kit (JDK) 21.
- Git.
- IntelliJ IDEA, Eclipse, or another Java IDE.
- Maven Wrapper (included with a generated Maven project).
- PostgreSQL will be required when database persistence is introduced.

Check your tools:

```bash
java -version
git --version
```

Once the Maven project exists, check the wrapper and its JDK:

```bash
./mvnw -version
```

On Windows, use `mvnw.cmd` instead of `./mvnw`.

### Generate the initial application

Use [Spring Initializr](https://start.spring.io/) with:

| Setting | Value |
|---|---|
| Project | Maven |
| Language | Java |
| Spring Boot | Stable 4.x patch compatible with Java 21 |
| Group | `com.nexus` |
| Artifact | `nexus-api` |
| Name | `nexus-api` |
| Package name | `com.nexus.api` |
| Packaging | Jar |
| Java | 21 |

Initial dependencies:

- Spring Web
- Validation

Add database and testing dependencies as the corresponding sprint tasks begin. Keep dependency versions managed by Spring Boot unless a documented compatibility reason requires otherwise.

### Run and build

Run from the project root. For first-time setup, copy `.env.example` to `.env`
and set a local PostgreSQL password. Keep an existing `.env` and use the password
that initialized the Docker volume. Changing the file alone does not reset a database
password. The local Spring profile reads this file automatically. Environment
variables set in the shell or IDE take precedence.

```bash
docker compose up -d --wait
./mvnw spring-boot:run
./mvnw clean verify
```

The initial health endpoint is planned at:

```text
GET http://localhost:8080/api/v1/health
```

Expected response:

```json
{
  "application": "NEXUS",
  "status": "RUNNING"
}
```

The endpoint is considered implemented only after the application starts and the response has been verified locally.

## JWT authentication and permissions

For **AWS Cognito**, follow the [user pool and Swagger login guide](infra/README.md).
The Cognito profile uses app client IDs and Cognito groups. The generic issuer
settings below apply when the Cognito profile is off.

NEXUS verifies OAuth2 bearer access tokens. Sign-in and token issuance belong to
your identity provider. Set `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUERURI`
to its trusted HTTPS issuer before startup. The issuer must support discovery or
you can also configure `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI`.
Keep the issuer configured for issuer validation. Until configured, protected
endpoints deny access. Health and Swagger remain public. The separate Actuator
listener is bound to loopback.

Use HTTPS and `Authorization: Bearer <access-token>`. Configure the provider to
include an expiration, a stable subject, audience `nexus-api`, and an array of
uppercase role names in the top-level `roles` claim, for example
`"roles": ["CUSTOMER"]`. Only trusted administrators should assign these claims.

| Role | Access in addition to browsing products |
|---|---|
| ADMIN | Product writes and dead letter inspection and recovery |
| WAREHOUSE_MANAGER | Inventory reads and writes |
| CUSTOMER | Place orders and read own orders |
| SUPPORT_AGENT | Read any order by ID, excluding customer email |

Roles are additive. The legacy `nexus.admin` scope only grants dead letter access.
No access token or an invalid token on a protected GET returns 401. A valid token
with insufficient permissions returns 403.

Checkout requires a verified email in the token (`email` and boolean
`email_verified: true`). Send the following body to `POST /api/v1/orders`
with an existing product and sufficient stock.

```json
{"items":[{"productId":"123e4567-e89b-12d3-a456-426614174000","warehouseCode":"BER","quantity":2}]}
```

A successful checkout returns 201 and a Location header for `GET /api/v1/orders/{id}`.
Each submission creates a separate order. Avoid automatic checkout retries.
Customer ownership uses the pair of issuer and subject. Another customer's order
returns 404. Pre-V11 orders have no verified owner and are visible only to support.

## Swagger UI and Postman

With NEXUS running locally, open [Swagger UI](http://localhost:8080/swagger-ui.html)
or download the [OpenAPI document](http://localhost:8080/v3/api-docs).

Import the [Product Catalogue collection](postman/NEXUS.postman_collection.json)
into Postman. Set the private environment variable `accessToken` to an ADMIN
token without the Bearer prefix, then run all requests in order. The collection defaults to
`http://localhost:8080`. Set `baseUrl` to override it. Use a disposable database
because each run creates a product and leaves it active after testing reactivation.

To run the same checks from the command line with Newman installed, use

```sh
newman run postman/NEXUS.postman_collection.json -e /path/to/private-environment.json
```

## API overview

The first API module is the Product Catalogue.

| Method | Endpoint | Purpose | Response |
|---|---|---|---|
| GET | `/api/v1/products` | List products | `200 OK` |
| GET | `/api/v1/products/{id}` | Retrieve a product | `200 OK` |
| POST | `/api/v1/products` | Create a product | `201 Created` |
| PUT | `/api/v1/products/{id}` | Replace product details | `200 OK` |
| DELETE | `/api/v1/products/{id}` | Deactivate a product | `204 No Content` |
| POST | `/api/v1/products/{id}/activate` | Restore a product | `200 OK` |

The list defaults to `?active=true&page=0&size=20`. Use `active=false` for inactive products.
Pages start at zero and accept 1–100 products, sorted by name and then ID.
The response contains `content` and a `page` object with `number`, `size`, `totalElements` and `totalPages`.
Inactive products remain available by ID and retain their unique SKU.

Example create request:

```http
POST /api/v1/products
Content-Type: application/json
```

```json
{
  "name": "Wireless Mouse",
  "sku": "NEX-MOU-001",
  "unitPrice": 29.99,
  "currency": "EUR"
}
```

POST returns the product and its URL in the Location header. SKU uniqueness is case-insensitive.
PUT uses the same fields except SKU, which is immutable. Both requests accept an optional
description. Omitting it on PUT clears the previous description. Prices must be non-negative
with at most 15 integer and 4 fractional digits. Currency requires three uppercase letters.

Common error responses:

- `400 Bad Request` — malformed or invalid request.
- `404 Not Found` — requested resource does not exist.
- `409 Conflict` — conflict with existing state, such as a duplicate SKU.
- `500 Internal Server Error` — unexpected server-side failure.

Errors use `application/problem+json`. Body validation failures include an `errors` object keyed by field name.

## Inventory idempotency

All three inventory POST endpoints (`/receive`, `/reserve`, `/release` under
`/api/v1/inventory`) require an `Idempotency-Key` header.
Send a fresh UUID for each intentional operation. Reuse it for retries of that
same request, including after a timeout. Replace the sample product ID with one
that has stock in the warehouse.

```http
POST /api/v1/inventory/reserve
Content-Type: application/json
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000

{"productId":"123e4567-e89b-12d3-a456-426614174000","warehouseCode":"BER","quantity":5}
```

A successful retry returns the original 200 balance, even if stock has since changed.
Warehouse codes ignore case and surrounding whitespace. Changing operation, product, warehouse
or quantity with the same successful key returns 409. A missing or malformed key
returns 400. Failed operations roll back the key. Keys are shared across all three endpoints.

Retry protection lasts seven days (168 hours) from the original transaction.
Retries do not extend it. After expiry the original response may still be replayed
until cleanup deletes the receipt. After deletion the same key can change stock
again. Verify older operations before resubmitting them.

By default, the UTC cleanup job removes up to 1,000 completed, expired receipts
per minute. Set `inventory.receipts.cleanup-batch-size` to change the limit per run.
It leaves inventory balances unchanged. Set `inventory.receipts.cleanup-cron`
to a six-field Spring cron expression or `-` to pause deletion. V6 gives
pre-existing receipts a full retention window starting at migration time.

## Monitor inventory cleanup locally

Start or restart NEXUS with the updated dependencies and run the monitoring stack
from the repository root using Docker Desktop.

```sh
docker compose -f monitoring/compose.yaml up -d --build
```

Open [Grafana](http://127.0.0.1:3000/d/nexus-cleanup) for the read-only dashboard
and [Prometheus alerts](http://127.0.0.1:9090/alerts) for rule states. The first
scheduled run can take one minute, plus up to 15 seconds for the scrape.
The local stack uses Docker Desktop's `host.docker.internal` and binds published ports
to loopback. Keep this anonymous viewer configuration local.

Actuator runs on 127.0.0.1:9091. Inspect [health](http://127.0.0.1:9091/actuator/health),
[metrics](http://127.0.0.1:9091/actuator/metrics) or the
[Prometheus feed](http://127.0.0.1:9091/actuator/prometheus).
Successful batches log deleted rows, configured limit and elapsed milliseconds at INFO.
Failures log the consecutive failure count and exception at ERROR. An empty successful
batch resets the failure streak. Counters reset on application restart.

| Alert | Trigger | First check |
|---|---|---|
| NexusUnavailable | Scrapes fail for one minute | App process and management port |
| CleanupFailing | Two or more consecutive failures | Cleanup exception and database connectivity |
| CleanupStalled | Healthy scrape but no success in roughly five minutes | Cron configuration and scheduler thread |

These thresholds assume the default one-minute schedule. Adjust `monitoring/alerts.yml`
when changing or disabling it. Alerts are visible locally. No external notifications
are configured. The Prometheus image build runs the alert tests. To rerun them and
stop the monitoring services, use

```sh
docker compose -f monitoring/compose.yaml exec -w /etc/prometheus prometheus promtool test rules alerts.test.yml
docker compose -f monitoring/compose.yaml down
```

## Development roadmap

The roadmap is organized around working deliverables rather than simply completing tutorials.

| Sprint | Focus | Deliverable |
|---|---|---|
| 01 | Java, HTTP, REST, Spring Boot fundamentals | Working Product API foundation |
| 02 | PostgreSQL, JPA, relationships, transactions | Persistent Product Catalogue |
| 03 | DTOs, validation, exception handling | Consistent API contracts |
| 04 | Testing, Mockito, Testcontainers, OpenAPI | Tested and documented API |
| 05 | Spring Security, OAuth2 / JWT | Protected API endpoints |
| 06 | Customer and Order modules | Order lifecycle foundation |
| 07 | Inventory and concurrency | Safe stock reservation |
| 08 | Redis and performance | Measured caching improvements |
| 09 | Kafka and event-driven workflows | Asynchronous order events |
| 10 | Docker and CI/CD | Repeatable build and deployment |
| 11 | AWS and Terraform | Reproducible cloud infrastructure |
| 12 | Observability and Kubernetes | Operable deployment and monitoring |

The roadmap may be adjusted when implementation or testing reveals a better sequence.

## Engineering principles

1. **Understand before abstracting:** avoid unnecessary frameworks, patterns, and dependencies.
2. **Keep boundaries clear:** controllers handle HTTP, services enforce business workflows, and repositories handle persistence.
3. **Validate at boundaries:** reject invalid input early, but enforce critical business invariants in the domain/application layer too.
4. **Protect data integrity:** use database constraints and transactions where appropriate.
5. **Test behavior:** cover success paths, invalid input, edge cases, and failure scenarios.
6. **Design for failure:** consider retries, timeouts, duplicate requests, and partial failures as the system grows.
7. **Secure by default:** do not commit secrets; use configuration and environment variables.
8. **Measure before optimizing:** introduce caching and performance changes based on evidence.
9. **Document trade-offs:** record why an architectural decision was made, not only what was selected.
10. **Keep the project runnable:** every meaningful change should build and pass the relevant tests.

## Testing strategy

- **Unit tests:** test domain rules and service behavior in isolation.
- **Web/API tests:** verify request mapping, validation, status codes, and response bodies.
- **Repository tests:** verify persistence behavior.
- **Integration tests:** verify components working together, using Testcontainers for dependencies where appropriate.
- **Regression tests:** preserve fixes for previously discovered defects.

A feature is not complete merely because it works once from the IDE. It should have repeatable tests.

## Project status

**Current stage:** Sprint 01 — Foundation.

- [ ] Verify JDK, Git, and Maven Wrapper.
- [ ] Generate the Spring Boot project.
- [ ] Implement the health endpoint.
- [x] Design the Product API contract.
- [x] Implement Product CRUD endpoints.
- [ ] Add PostgreSQL persistence.
- [ ] Add validation and consistent error handling.
- [ ] Add automated tests.
- [ ] Document API behavior.

This checklist should be updated as work is completed. Planned features are not represented as implemented features.

## Contributing

This is a learning project, so every change should be understandable and reviewable.

1. Create a focused branch, for example `feature/product-create-api`.
2. Make one logical change at a time.
3. Add or update tests.
4. Run `./mvnw clean verify`.
5. Review the diff and remove accidental files or secrets.
6. Open a pull request with the problem, implementation, tests, and design trade-offs.

Suggested commit style:

```text
feat: add product creation endpoint
test: cover duplicate product SKU
fix: reject negative product quantity
docs: document product API
refactor: separate product business logic
```

## Learning resources

- [Spring Boot Documentation](https://docs.spring.io/spring-boot/index.html)
- [Spring Guides](https://spring.io/guides)
- [Java Documentation](https://docs.oracle.com/en/java/)
- [Maven Documentation](https://maven.apache.org/guides/)
- [PostgreSQL Documentation](https://www.postgresql.org/docs/)
- [JUnit 5 User Guide](https://junit.org/junit5/docs/current/user-guide/)
- [Testcontainers Documentation](https://java.testcontainers.org/)
- [OpenAPI Specification](https://spec.openapis.org/oas/latest.html)

## Project philosophy

> Build it. Test it. Break it. Understand it. Improve it.

NEXUS is not intended to be a collection of technologies. It is intended to demonstrate the engineering judgment required to build and maintain reliable backend systems.

## Recover failed order confirmations

After five failures, the worker sets `failed_at` and stops polling that outbox row.
The admin API is locked by default. Configure a trusted HTTPS issuer using
`SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUERURI`. Issue the `nexus.admin` scope
only to authorized operators. Tokens must target the `nexus-api` audience and
identify the operator in `sub`. Use HTTPS and send `Authorization: Bearer <token>`.

1. Call `GET /api/v1/admin/dead-letters?page=0` for up to 50 failed orders, oldest
   first. The response omits recipient addresses and raw SMTP errors.
2. Resolve the cause and check the provider's delivery history. Copy the exact
   `failedAt` timestamp from the response.
3. Call `POST /api/v1/admin/dead-letters/{orderId}/retry` with JSON like
   `{"failedAt":"2026-12-31T12:00:00.123456Z","acceptDuplicateRisk":false}`.
   A 202 queues a new cycle of up to five attempts. A 409 means the row is no
   longer eligible, the timestamp is stale, or acknowledgement is required.
4. Check `confirmation_recovery_audit` for the operator and original failure.
   The worker reuses the order's provider key. For rows created at least 24 hours
   ago, verify delivery before explicitly setting `acceptDuplicateRisk` to true.
   The age check uses row creation as a conservative estimate. Provider support
   varies and delivery is not guaranteed exactly once.
