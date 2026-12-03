# Multi-Tenant WMS Platform (Spring Boot Multi-Module Project)

A multi-module **Java 21 + Spring Boot 3.5.x + Spring Cloud 2025.0.x** Maven workspace containing **Spring Cloud Gateway (`wms-api-gateway`)**, all **10 Warehouse Management System microservices**, a shared **`wms-common`** library, and **Debezium MongoDB Outbox Connector JSON configs**.
<img width="1898" height="989" alt="WMS Platform-UI" src="https://github.com/user-attachments/assets/060d4c41-eac4-4a62-821e-4f128e066572" />


Each microservice (and the API Gateway) builds its own independent, executable Spring Boot fat JAR and includes its own `Dockerfile`.

## Module Structure & Ports

| Module | Type | Port | MongoDB Database | Key Patterns |
| :--- | :--- | :---: | :--- | :--- |
| `wms-common` | Shared Library JAR | — | — | `TenantContext`, `OutboxPublisher`, `IdempotencyService` |
| `wms-api-gateway` | Executable JAR | `8080` | — (Redis) | Spring Cloud Gateway WebFlux, OAuth2 JWT `tenant_id` extraction, Redis per-tenant rate limiting |
| `wms-tenant-service` | Executable JAR | `8081` | `wms_tenant_db` | Tenant onboarding, isolation tier, feature flags |
| `wms-rules-service` | Executable JAR | `8082` | `wms_rules_db` | Customer-specific rule evaluation (FEFO/FIFO/LIFO) + Outbox |
| `wms-catalog-service` | Executable JAR | `8083` | `wms_catalog_db` | Dynamic SKU attributes (MongoDB Attribute Pattern) |
| `wms-inbound-service` | Executable JAR | `8084` | `wms_inbound_db` | ASN receiving + Transactional Outbox |
| `wms-inventory-service` | Executable JAR | `8085` | `wms_inventory_db` | Optimistic Locking (`@Version`), Redis Lock, Idempotent Consumer |
| `wms-putaway-service` | Executable JAR | `8086` | `wms_putaway_db` | Directed putaway tasks |
| `wms-order-service` | Executable JAR | `8087` | `wms_order_db` | Sales orders, wave planning + Transactional Outbox |
| `wms-picking-service` | Executable JAR | `8088` | `wms_picking_db` | RF pick execution & cartonization |
| `wms-shipping-service` | Executable JAR | `8089` | `wms_shipping_db` | Carrier labels, manifests + Transactional Outbox |
| `wms-analytics-service` | Executable JAR | `8090` | `wms_analytics_db` | CQRS & 3PL billing aggregation |

## Quick Start
### 0. AI supervisor 
<img width="436" height="886" alt="WMS AICopilot" src="https://github.com/user-attachments/assets/c322231b-a18d-4f64-8771-c89974c4d839" />

### 1. Start Local Infrastructure (MongoDB Replica Set, Redis, Kafka, Debezium Connect, OpenSearch)
```bash
docker compose up -d
```
Debezium Kafka Connect REST API is exposed on `http://localhost:8093` (mapped from container port `8083` to avoid colliding with `wms-catalog-service`).

### 2. Register Debezium MongoDB Outbox Connectors
```bash
chmod +x debezium/register-connectors.sh
./debezium/register-connectors.sh per-service
# Or for a single unified connector in local dev:
./debezium/register-connectors.sh unified
```

### 3. Build All 11 Executable JARs (API Gateway + 10 Microservices)
```bash
mvn clean package -DskipTests
```

### 4. Run API Gateway & Microservices
```bash
java -jar wms-api-gateway/target/wms-api-gateway-1.0.0-SNAPSHOT.jar
java -jar wms-rules-service/target/wms-rules-service-1.0.0-SNAPSHOT.jar
java -jar wms-order-service/target/wms-order-service-1.0.0-SNAPSHOT.jar
java -jar wms-inventory-service/target/wms-inventory-service-1.0.0-SNAPSHOT.jar
```

### 5. Send Traffic Through the API Gateway (`:8080`)
```bash
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "X-Tenant-Id: CUST_PHARMA_01" \
  -H "X-Warehouse-Id: WH_BLR_01" \
  -d '{"orderNumber":"ORD-1001","waveId":"W-01","skuCode":"SKU-99","requestedQty":10,"priority":"HIGH","status":"CREATED"}'
```

### 6. RDT functions

<img width="1895" height="938" alt="RDT- SCAN-Portal" src="https://github.com/user-attachments/assets/8342aec5-3a4c-4a7b-b09b-289da0c2af81" />


*For production JWT enforcement, set `WMS_SECURITY_ENABLED=true` and `OIDC_ISSUER_URI=<your-keycloak-or-okta-issuer>` on `wms-api-gateway`.*

