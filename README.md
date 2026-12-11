# Maker-chat Service KDB

| | |
|---|---|
| **Document** | Service overview |
| **Service** | `maker-chat-service-kdb` |
| **Applies to** | Version 1.0.0 |
| **Last updated** | 11 December 2026 |

## 1. Purpose

Maker-chat Service KDB is the data service of the BBH Maker-chat platform for the KDB database. It receives a SQL statement that the Maker-chat application has generated from a user's question, executes it in KDB and returns the result as a table in JSON. With every answer it reports what the caller needs to audit the request: a trace identifier, the time spent and the number of rows.

The service is deliberately narrow. It holds no data of its own and keeps no state between requests. Prompts and their versions, user roles and permissions, usage metrics and the audit log are owned by the Maker-chat application backend, which is the only intended caller of this service.

## 2. Position in the platform

```text
User
  |  question
  v
Maker-chat GUI
  |
  v
Maker-chat application backend      prompts, roles, metrics, audit log
  |  1. sends the question with the active prompt of the domain
  |     to the AI service and receives a SQL statement
  |  2. sends the SQL statement to the data service of the domain
  v
Data services, one per database
  |-- Maker-chat Service KDB (this repository)  -->  KDB
  |-- data service for Oracle
  `-- further data services
```

Each database has its own data service. The contract described in the [API reference](docs/API.md) is intended as the common contract for all of them, so that the application backend can address every data service in the same way.

## 3. Capabilities

- Executes one SQL statement per request through the KDB SQL interface and returns the result as rows of text values.
- Reports each request as one stage of the request pipeline: trace identifier, duration in milliseconds, row count, the executed statement and, on failure, the KDB error message.
- Maintains a small pool of validated KDB connections.
- Publishes its API as OpenAPI 3.1 with an interactive Swagger UI.
- Exposes health information for the container platform.

## 4. Quick start

The commands below build and start the service outside the BBH network. Inside the BBH network, omit `-PpublicRepos`. If the checkout has no `gradle/wrapper` directory, use a local Gradle 8 installation and type `gradle` instead of `./gradlew`. Details are in the [installation and deployment guide](docs/SETUP.md).

```bash
./gradlew -PpublicRepos clean check bootJar

KDB_HOST=<kdb-host> KDB_PORT=<kdb-port> KDB_USERNAME=<account> KDB_PASSWORD=<password> \
  java -jar build/libs/maker-chat-service-kdb-1.0.0-SNAPSHOT.jar

curl -X POST http://localhost:8082/api/kdb/query \
  -H 'Content-Type: text/plain' \
  -H 'X-Request-Id: demo-1' \
  --data-binary "SELECT sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY sym"
```

Swagger UI is then available at `http://localhost:8082/swagger-ui.html`.

## 5. Documentation

| Document | Content |
|---|---|
| [Installation and deployment guide](docs/SETUP.md) | Prerequisites, build inside and outside the BBH network, configuration, local run, container image, deployment to OpenShift, operation and troubleshooting |
| [API reference](docs/API.md) | Endpoint, request, response, errors, value formats, tracing, OpenAPI |
| [Testing guide](docs/TESTING.md) | Test levels, how to run them, coverage requirement, performance limits |

## 6. Technology

| Area | Choice |
|---|---|
| Language and runtime | Java 17 |
| Framework | Spring Boot 3.5 (Spring MVC, Actuator) |
| KDB access | KX `javakdb` driver with Apache Commons Pool |
| API description | springdoc-openapi (OpenAPI 3.1, Swagger UI) |
| Build and delivery | Gradle, Jenkins pipelines, OpenShift |
| Tests | Spock (Groovy) with JaCoCo coverage |
