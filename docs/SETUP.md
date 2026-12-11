# Installation and Deployment Guide

| | |
|---|---|
| **Document** | Installation and deployment guide |
| **Service** | `maker-chat-service-kdb` |
| **Applies to** | Version 1.0.0 |
| **Last updated** | 11 December 2026 |

## 1. Scope

This guide describes how to build, configure, run and deploy Maker-chat Service KDB, both inside the BBH network and on a workstation outside it. It is written for developers and for the engineers who operate the service. The API itself is described in the [API reference](API.md).

## 2. Prerequisites

| Requirement | Detail |
|---|---|
| Java | JDK 17. The build requests a Java 17 toolchain and fails if none is installed. |
| Gradle | The Gradle wrapper of the source repository (`./gradlew`), or a local Gradle 8 installation. The build has been verified with Gradle 8.14.3. |
| Dependency repositories | Inside the BBH network: the BBH Nexus repository configured in `build.gradle` and `settings.gradle`. Outside the BBH network: Maven Central and the Gradle Plugin Portal. |
| KDB | A KDB process that is reachable from the service and offers the KDB SQL interface (`.s.e`). An account with read-only permissions is recommended. |
| Container platform | OpenShift and the BBH Jenkins pipelines, for deployments to the R&D, QC and production environments. |

If a checkout does not contain the `gradle/wrapper` directory, `./gradlew` stops with `Could not find or load main class org.gradle.wrapper.GradleWrapperMain`. In that case use a local Gradle installation and replace `./gradlew` with `gradle` in the commands below.

## 3. Build

### 3.1 Inside the BBH network

```bash
./gradlew clean check      # compiles, runs all tests, enforces the coverage requirement
./gradlew assemble         # builds build/libs/maker-chat-service-kdb-<version>.jar
```

Dependencies and Gradle plugins are resolved from the BBH Nexus repository. The build includes the BBH monitoring library `splunk-monitoring`.

### 3.2 Outside the BBH network

Add the property `publicRepos` to every command:

```bash
./gradlew -PpublicRepos clean check
./gradlew -PpublicRepos assemble
```

With this property the build resolves dependencies from Maven Central and plugins from the Gradle Plugin Portal, and leaves out the BBH monitoring library, which is available from the BBH Nexus repository only. The application code and the API are identical in both builds.

To apply the property permanently on a workstation, add the line `publicRepos=true` to `~/.gradle/gradle.properties`.

### 3.3 Version of the artifact

The version defaults to `1.0.0-SNAPSHOT`. The pipelines set it with `-PartifactVersion=<version>`.

### 3.4 Build results

| Result | Location |
|---|---|
| Executable JAR | `build/libs/maker-chat-service-kdb-<version>.jar` |
| Test report | `build/reports/tests/test/index.html` |
| Coverage report | `build/reports/jacoco/test/html/index.html` |

## 4. Configuration

### 4.1 Settings

| Property | Environment variable | Default | Description |
|---|---|---|---|
| `kdb.host` | `KDB_HOST` | none | Host name of the KDB process |
| `kdb.port` | `KDB_PORT` | none | Port of the KDB process |
| `kdb.username` | `KDB_USERNAME` | none | KDB account |
| `kdb.password` | `KDB_PASSWORD` | none | Password of the KDB account |
| `server.port` | `SERVER_PORT` | `8082` | HTTP port of the service |
| `spring.profiles.active` | `SPRING_PROFILES_ACTIVE` | none | Configuration profile, see 4.2 |
| `springdoc.swagger-ui.enabled` | `SPRINGDOC_SWAGGER_UI_ENABLED` | `true` | Serves Swagger UI |
| `springdoc.api-docs.enabled` | `SPRINGDOC_API_DOCS_ENABLED` | `true` | Serves the OpenAPI document |

Every property can also be passed on the command line, for example `--kdb.host=<kdb-host>`.

### 4.2 Profiles

The repository contains one profile, `rd`, in `src/main/resources/application-rd.yml`. It defines the KDB host and port of the R&D environment and reads the KDB account from the environment variables `KDB_USER` and `KDB_PASSWORD`.

The deployment pipelines start the service with the profile of the target environment (`rd`, `qc` or `prod`). For every profile other than `rd`, the KDB settings of section 4.1 must be supplied through environment variables on the Deployment, or through an additional file `application-<profile>.yml`.

### 4.3 Credentials

Credentials must never be committed to the repository.

- On a workstation, the service reads a file named `.env` from the working directory at start-up. The file is excluded from version control. Its entries resolve placeholders such as `${KDB_USER}` in the profile files:

  ```properties
  KDB_USER=<account>
  KDB_PASSWORD=<password>
  ```

  Entries of `.env` are not mapped to `kdb.*` properties directly. To set those without a profile, use real environment variables or command-line arguments.
- On OpenShift, provide the credentials to the Deployment as environment variables from a Secret. The deployment template in `deploy.yaml` does not define them.

### 4.4 Connection pool

The connection pool is fixed in `KdbConfig` and is not configurable.

| Setting | Value |
|---|---|
| Maximum number of KDB connections | 5 |
| Idle connections kept open | At most 2 |
| Maximum wait for a free connection | 30 seconds |
| Validation | Each connection is checked with a trivial call before it is used |

## 5. Run on a workstation

### 5.1 Against any KDB process

```bash
KDB_HOST=<kdb-host> KDB_PORT=<kdb-port> KDB_USERNAME=<account> KDB_PASSWORD=<password> \
  java -jar build/libs/maker-chat-service-kdb-1.0.0-SNAPSHOT.jar
```

### 5.2 Against the R&D environment, inside the BBH network

Create the `.env` file of section 4.3 in the working directory, then start the service with the `rd` profile:

```bash
java --add-opens=java.base/java.nio=ALL-UNNAMED \
  -jar build/libs/maker-chat-service-kdb-1.0.0-SNAPSHOT.jar --spring.profiles.active=rd
```

The JVM option is the one the container image sets in `JAVA_OPTS`. A build made inside the BBH network also loads the BBH monitoring library, which is configured under `splunkConfig` in the application settings.

### 5.3 Verify the start

| Check | Command | Expected result |
|---|---|---|
| Health | `curl http://localhost:8082/actuator/health` | `{"status":"UP"}` |
| API description | Open `http://localhost:8082/swagger-ui.html` | Swagger UI with the operation `POST /api/kdb/query` |
| Query | See below | HTTP 200 and a JSON table |

```bash
curl -X POST http://localhost:8082/api/kdb/query \
  -H 'Content-Type: text/plain' \
  -H 'X-Request-Id: verify-1' \
  --data-binary "SELECT sym, SUM(volume) AS volume FROM trades WHERE date = DATE '2026-01-30' GROUP BY sym"
```

The service connects to KDB when the first query arrives, not at start-up. A wrong host, port or account therefore shows on the first query, as an HTTP 500 response with the reason in the field `error`.

## 6. Container image

The image is defined in `Dockerfile`.

| Aspect | Detail |
|---|---|
| Base image | OpenJDK 17 on UBI 9, pulled from the BBH image registry |
| Application | The build context must contain the JAR under the name `maker-chat-service-kdb.jar` |
| User | Runs as a non-root user; `/app` is group-writable for the arbitrary user IDs of OpenShift |
| Port | `8082` |

| Environment variable of the image | Default | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `rd` | Configuration profile |
| `APP_PORT` | `8082` | HTTP port |
| `JAVA_OPTS` | `--add-opens=java.base/java.nio=ALL-UNNAMED` | JVM options |

The pipelines build the image on OpenShift. To build it by hand inside the BBH network:

```bash
cp build/libs/maker-chat-service-kdb-<version>.jar maker-chat-service-kdb.jar
docker build -t maker-chat-service-kdb:<version> .
```

## 7. Deployment to OpenShift

Deployments are carried out by the Jenkins pipelines in the root of the repository. Environment-specific values, such as OpenShift projects, route host names and image repositories, are kept in `params.groovy`; shared pipeline steps are in `helper.groovy`.

| Step | Pipeline | What it does | Parameters |
|---|---|---|---|
| 1. Build the artifact | `Jenkinsfile-artifact` | Checks out the branch, runs `./gradlew clean check`, builds the JAR and publishes it to Nexus | `buildType` (`SNAPSHOT` or `RELEASE`), `deployBranch`, `deployVersion` |
| 2. Build the image | `Jenkinsfile-docker` | Downloads the JAR of the given version from Nexus, builds the image with the OpenShift BuildConfig of `bc.yaml` and pushes it to the image registry | `deployVersion` |
| 3. Deploy to R&D | `Jenkinsfile-rd` | Tags the image for the environment and rolls out the Deployment with profile `rd` | `deployVersion` |
| 4. Deploy to QC | `Jenkinsfile-qc` | As above, with profile `qc` | `deployVersion` |
| 5. Deploy to production | `Jenkinsfile-prod` | Copies the image to the production registry and rolls out the Deployment with profile `prod` | `deployVersion` |

Step 1 fails when a test fails or when test coverage is below the required 60%.

Steps 2 to 5 copy images between registries with Skopeo. The Jenkins agent must provide the registry logins in the file `/etc/secrets/nexus-push-secret/.dockerconfigjson`, with one login for every registry host and port that a pipeline copies an image to or from.

The deployment pipelines process the template `deploy.yaml`, which creates:

| Resource | Detail |
|---|---|
| Deployment | One replica, strategy `Recreate`, container port `8082`, memory limit from the pipeline parameters, readiness probe on `/actuator/health/readiness` |
| Service | Port `80`, forwarding to container port `8082` |
| Route | TLS terminated at the edge, host name from the pipeline parameters |

### 7.1 Verification after a deployment

1. The rollout completes and the pod reports ready.
2. `GET <route>/actuator/health` returns `{"status":"UP"}`.
3. A query through `POST <route>/api/kdb/query` returns HTTP 200 with rows. This is the first moment the KDB host, port and account are used.
4. The application log contains the line `kdb query done [traceId=...]` for that query.

## 8. Operation

### 8.1 Health

| Endpoint | Use |
|---|---|
| `/actuator/health` | Overall status |
| `/actuator/health/readiness` | Readiness probe of the Deployment. Spring Boot serves it on Kubernetes and OpenShift only; on a workstation it answers HTTP 404. |

The health status describes the service itself. It does not test the KDB connection.

### 8.2 Logging

Every query writes the following lines to the application log. The trace identifier is the value of the request header `X-Request-Id`, see the [API reference](API.md).

| Level | Line | Meaning |
|---|---|---|
| INFO | `kdb sql: .s.e["..."]` | The call sent to KDB |
| INFO | `kdb query done [traceId=...] rows=... durationMs=...` | The query succeeded |
| ERROR | `kdb query failed [traceId=...] sql=...` | The query failed; the stack trace follows |

The log contains the full text of every SQL statement. Handle the log with the same care as the data the statements refer to.

### 8.3 Security

- The service does not authenticate its callers and does not inspect the statements it receives. It must be reachable only by the Maker-chat application backend, which validates statements before it sends them.
- The KDB account should be limited to read access.
- Swagger UI and the OpenAPI document are served in every environment. They can be switched off with the two `springdoc` properties of section 4.1.

### 8.4 Limits

- The service applies no timeout to a running KDB call. A long query occupies one of the five connections until KDB answers. Callers should apply their own timeout.
- A request that finds all connections busy waits up to 30 seconds for one and then fails.

## 9. Troubleshooting

| Symptom | Cause | Action |
|---|---|---|
| Build stops with `Cannot find a Java installation ... languageVersion=17` | No JDK 17 on the machine | Install JDK 17 |
| Build cannot resolve plugins or dependencies outside the BBH network | The BBH Nexus repository is not reachable | Build with `-PpublicRepos`, section 3.2 |
| `./gradlew` stops with `GradleWrapperMain` not found | The checkout has no `gradle/wrapper` directory | Use a local Gradle installation, section 2 |
| HTTP 500, `error` ends with `Request Error KDB: Connection refused` | KDB is not reachable at the configured host and port | Check `kdb.host`, `kdb.port` and the network path |
| HTTP 500, `error` ends with `Request Error KDB: access` | KDB rejected the account | Check the account and password, section 4.3 |
| HTTP 500, `error` contains `Request Error KDB:` followed by a short KDB message, for example a table or column name | KDB rejected the statement | Review `executedSql` and `executedKdbSql` in the response |
| HTTP 500, `error` contains `KDB returned an unexpected result type` | The statement did not produce a table | Send a `SELECT` statement |
| HTTP 500, `error` contains `Connection Pools Error: Timeout waiting for idle object` | All five connections were busy for 30 seconds | Look for long-running queries in KDB |
| The statement reaches KDB as `SELECT+...%2C...` | The request was sent as form data | Send the body as `text/plain`, see the [API reference](API.md) |
| HTTP 400 | The request has no body | Send the SQL statement as the request body |
| `/actuator/health/readiness` answers HTTP 404 on a workstation | Probes are served on Kubernetes and OpenShift only | Use `/actuator/health` |
