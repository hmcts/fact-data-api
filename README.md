# FaCT Data API
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=uk.gov.hmcts.reform%3Afact-data-api&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=uk.gov.hmcts.reform%3Afact-data-api)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=uk.gov.hmcts.reform%3Afact-data-api&metric=coverage)](https://sonarcloud.io/summary/new_code?id=uk.gov.hmcts.reform%3Afact-data-api)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=uk.gov.hmcts.reform%3Afact-data-api&metric=ncloc)](https://sonarcloud.io/summary/new_code?id=uk.gov.hmcts.reform%3Afact-data-api)

Spring Boot API for the Find a Court or Tribunal (FaCT) service.

This README is written for internal contributors who need to run the service locally and ship changes safely.

## What is in this repo

- Java 25 Spring Boot service (`src/main`) with PostgreSQL persistence
- Flyway schema/data migrations (`src/main/resources/db/migration`)
- Multiple test suites:
  - unit (`src/test`)
  - integration (`src/integrationTest`, Testcontainers-backed)
  - smoke (`src/smokeTest`, against a running instance)
  - functional (`src/functionalTest`, against a running instance with auth)
- Deployment config:
  - Helm chart (`charts/fact-data-api`)
  - Terraform (`infrastructure`)

## Prerequisites

- Java 25
- Docker (for local Postgres and integration tests)
- Access to required internal secrets/values (AAD, OS key, storage config)

Optional but recommended:

- IntelliJ IDEA with Lombok support enabled

## IntelliJ Dev Container

The repository includes an IntelliJ-first [Dev Container](https://containers.dev/) with Java 25, Gradle, Docker for Testcontainers, Terraform formatting support, GitHub Copilot CLI, PostgreSQL 17, and Azurite. Docker must be running and the local `.env` file described below must exist before the container is created.

To open the existing checkout in the container:

1. Open the repository in IntelliJ IDEA.
2. Open `.devcontainer/devcontainer.json`.
3. Click the Dev Container gutter action and select **Create Dev Container and Mount Sources**.
4. Select the `fact-data-api` configuration, then choose **Build Container and Continue**.
5. Wait for IntelliJ to start its backend in the container and reconnect through JetBrains Client.

Use **Mount Sources** for normal development so changes remain in the existing local checkout. The **Clone Sources** option creates a separate checkout and is not needed for this configuration.

The Gradle wrapper and Java 25 toolchain run inside the container. PostgreSQL and Azurite start automatically and are available to the application at `fact-database:5432` and `fact-storage:10000`. Common commands can be run from IntelliJ's terminal or Gradle tool window:

```bash
./gradlew test
./gradlew integration
./gradlew bootRun --args='--spring.profiles.active=dev'
```

GitHub Copilot is available both as the IntelliJ plugin and as the `copilot` terminal command. The dev container's `/home/vscode` directory is held in the local, project-scoped `devcontainer-home` Docker volume. This keeps GitHub CLI, Copilot CLI, and JetBrains backend sign-ins when IntelliJ recreates the container; credentials are not in the repository or mounted from the host. Sign in once from the JetBrains Client and run `copilot` then `/login` when prompted for CLI access.

The development container read-only mounts the host's `~/.gitconfig`, so Git identity, aliases, and signing settings remain consistent with macOS. The container cannot modify this file. This mount does not include the host GPG private key, so GPG signing settings in the host configuration require separate container GPG-key setup before commits can be signed.

The repository remote uses SSH (`git@github.com:hmcts/fact-data-api.git`). Docker Desktop forwards the macOS SSH agent to the development container, so the private key remains on the host. Load the GitHub-authorized key into the macOS agent before opening the container, then verify forwarding in the container terminal:

```bash
ssh-add -l
ssh -T git@github.com
git fetch
```

To deliberately remove the saved container credentials and settings, stop the dev container and remove only its home volume:

```bash
docker volume rm devcontainer_devcontainer-home
```

Docker Compose prefixes this volume with the Dev Container project name (`devcontainer` by default); confirm the exact name first with `docker volume ls` if IntelliJ uses a different project name.

The ignored `.env` file is loaded into the development container. Its Docker storage connection is mapped to `AZURE_STORAGE_CONNECTION_STRING` inside the IntelliJ backend, while the host-run connection remains available for development outside the container. Only use Terraform locally for formatting:

```bash
terraform -chdir=infrastructure fmt -recursive
```

Run Terraform initialization, validation, and planning through Jenkins. After changing either file under `.devcontainer`, use IntelliJ's **Rebuild Dev Container** action.

## Quick start (host app + Docker dependencies)

This is the most common workflow for local development.

1. Create a local `.env` file in the repository root with the values below:

| Variable | Required | Example | Purpose |
| --- | --- | --- | --- |
| `DB_HOST` | yes | `localhost` | Host app to Docker Postgres connection host |
| `DB_PORT` | yes | `5999` | Host app to Docker Postgres port |
| `DB_NAME` | yes | `fact` | Database name |
| `DB_USER` | yes | `fact` | Database username |
| `DB_PASSWORD` | yes | `fact` | Database password |
| `AZURE_TENANT_ID` | yes | `<tenant-id>` | Azure AD tenant for token validation |
| `AZURE_CLIENT_ID` | yes | `<client-id>` | Azure AD client ID |
| `APP_REG_ID` | yes | `<app-registration-id>` | Azure AD app ID URI |
| `AZURE_STORAGE_ACCOUNT_NAME` | yes | `devstoreaccount1` | Blob storage account |
| `AZURE_STORAGE_CONNECTION_STRING` | yes | `DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;AccountKey=<local-azurite-key>;BlobEndpoint=http://localhost:10000/devstoreaccount1;` | Blob storage connection for host-run app |
| `AZURE_STORAGE_BLOB_ENDPOINT` | yes when using the `dev` profile | `http://localhost:10000/devstoreaccount1` | Explicit Azurite endpoint used by Spring Cloud Azure in local diagnostics |
| `OS_KEY` | yes | `<ordnance-survey-key>` | Ordnance Survey API key |
| `AZURE_MANAGED_IDENTITY_ENABLED` | no | `false` | Disable managed identity locally |
| `TESTING_SUPPORT_ENABLE_API` | no | `true` | Enable `/testing-support/**` endpoints |
| `RUN_DB_MIGRATION_ON_STARTUP` | no | `true` | Run Flyway migrations on startup |
| `AZURITE_ACCOUNTS` | yes | `devstoreaccount1:<local-azurite-key>` | Local Azurite account and key |
| `DOCKER_AZURE_STORAGE_CONNECTION_STRING` | yes | `DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;AccountKey=<local-azurite-key>;BlobEndpoint=http://fact-storage:10000/devstoreaccount1;` | Blob storage connection used by Docker services |

Generate an emulator-only key and add the matching storage values to `.env`:

```bash
AZURITE_KEY="$(openssl rand -base64 32)"
cat >> .env <<EOF
AZURITE_ACCOUNTS=devstoreaccount1:${AZURITE_KEY}
AZURE_STORAGE_CONNECTION_STRING=DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;AccountKey=${AZURITE_KEY};BlobEndpoint=http://localhost:10000/devstoreaccount1;
AZURE_STORAGE_BLOB_ENDPOINT=http://localhost:10000/devstoreaccount1
DOCKER_AZURE_STORAGE_CONNECTION_STRING=DefaultEndpointsProtocol=http;AccountName=devstoreaccount1;AccountKey=${AZURITE_KEY};BlobEndpoint=http://fact-storage:10000/devstoreaccount1;
EOF
```

2. Start PostgreSQL, local blob storage, and the storage bootstrap container:

```bash
docker compose up -d fact-database fact-storage fact-storage-init
```

3. Load the env file and run the app:

```bash
set -a
source .env
set +a
./gradlew bootRun --args='--spring.profiles.active=dev'
```

4. Check service health:

```bash
curl http://localhost:8989/health
```

The service listens on `http://localhost:8989`.

## Alternative local run (full Docker)

Use this if you want app + DB both in containers.

```bash
./deploy_local_docker.sh
```

`deploy_local_docker.sh` requires a `.env` file, runs `./gradlew clean build` first, then starts Docker with `docker compose --env-file .env up --build -d`.
It expects `DOCKER_AZURE_STORAGE_CONNECTION_STRING` and `AZURITE_ACCOUNTS` in `.env`, and runs `fact-storage-init` to create `photos`, `csv` and `onspd` containers during startup.

## Running from IntelliJ

1. Open the project.
2. Ensure env vars from `.env` are applied to the run configuration.
3. Start `fact-database`, `fact-storage`, and `fact-storage-init` with Docker as shown above.
4. Set **Active profiles** to `dev`, then run `uk.gov.hmcts.reform.fact.data.api.Application`.

## Local developer diagnostics

The `dev` profile uses the existing `.env` values loaded by your shell or IDE. It adds
readable JSON, application/request debug logs, SQL logging, outgoing Feign request
summaries, and Swagger request timings. Queries taking more than 250 ms are logged;
connections held for more than 60 seconds produce a warning with their checkout stack.
Set `spring.datasource.hikari.leak-detection-threshold` to `0` when debugger pauses
make those warnings distracting.

Health stays at `/health`, `/health/liveness`, and `/health/readiness`. The other
diagnostic endpoints require a valid Azure AD bearer token:

| Endpoint | Use |
| --- | --- |
| `/loggers` | Inspect or change log levels without restarting |
| `/mappings` | Check registered controller routes |
| `/metrics` | Inspect JVM, HTTP, and connection-pool measurements |
| `/env`, `/configprops` | Inspect configuration with values masked |
| `/flyway` | Check applied database migrations |
| `/caches` | Inspect caches; authenticated DELETE requests can clear them |
| `/info` | Inspect runtime information |

## Authentication and API usage notes

- Public endpoints:
  - `/`
  - `/health` and `/health/readiness`
  - `/swagger-ui/*` and `/v3/api-docs`
  - `/testing-support/**` (only if `TESTING_SUPPORT_ENABLE_API=true`)
- Other endpoints require a valid Azure JWT.
- Admin-protected operations also require `X-User-Id` for auditing (except a small set of bootstrap/admin routes).

Useful links when running locally:

- Swagger UI: `http://localhost:8989/swagger-ui/index.html`
- OpenAPI JSON: `http://localhost:8989/v3/api-docs`

## Azure API Management

Terraform deploys the APIM-facing operations under `/fact` in the shared CFT API Management instances for AAT, demo, ITHC, perftest, and production. The public endpoint has the form:

```text
https://cft-api-mgmt.<environment>.platform.hmcts.net/fact
```

APIM requires a valid Microsoft Entra ID bearer token for the FACT API audience with the `Role.Fact.Admin` app role. It validates the token and forwards the original `Authorization` header to `fact-data-api`, where Spring Security validates the same token again. APIM subscription keys are not required.

The API definition is published to [cnp-api-docs](https://hmcts.github.io/cnp-api-docs/specs/fact-data-api-apim.json). Terraform downloads the document content during each Jenkins deployment, so a changed published specification updates APIM on the next Terraform run. The OpenAPI publication and Jenkins deployment run independently; if publication finishes after the merge deployment, the following Jenkins run reconciles APIM.

The app registration is managed outside this repository. Each environment must provide:

- `api-app-reg-id` in `fact-kv-<environment>`, containing the FACT API audience.
- The `Role.Fact.Admin` app role and the required role assignments.
- Jenkins access to the environment's shared CFT APIM subscription.

## Test commands

Run from repository root.

```bash
./gradlew test
./gradlew integration
./gradlew smoke
./gradlew functional
./gradlew check
./gradlew jacocoUnitTestReport
```

Notes:

- `jacocoUnitTestReport` runs unit tests and writes unit-only coverage to
  `build/reports/jacoco/unit/` (HTML and XML). The existing `jacocoTestReport` combines unit and
  integration execution data; use the unit-only report when assessing the unit coverage of new code.
- `integration` uses Testcontainers (`jdbc:tc:postgresql:17`) and needs Docker running.
- `smoke` targets `TEST_URL` (defaults to `http://localhost:8989`).
- `functional` also targets `TEST_URL` and needs extra auth env vars; see `src/functionalTest/README.md`.
- CI runs `./gradlew check` on push/PR to `master`.

## Database migrations (Flyway)

- Migration files live in `src/main/resources/db/migration`.
- Naming convention in this repo: `V1.xx__description.sql`.
- Keep version numbers unique; CI checks duplicates against `master`.

To run Flyway manually against local DB:

```bash
export FLYWAY_URL=jdbc:postgresql://localhost:5999/fact
export FLYWAY_USER=fact
export FLYWAY_PASSWORD=fact
./gradlew flywayMigrate
```

Data-api owns the ONSPD reference-data lifecycle. It discovers the latest hosted-table release,
downloads only large-user and terminated postcode fields, writes the reduced CSV to
`onspd/postcode-reference.csv`, and then imports it into PostgreSQL. The source catalogue URL and the
allowed hosted-table domain must be supplied with `ONSPD_CATALOGUE_URL` and
`ONSPD_ALLOWED_SERVICE_HOST`; neither external address has a source-controlled default. The API can start without
these values so environments without the scheduled import remain unaffected, but the synchronisation endpoint will
reject the request until both values have been configured.

An administrator or the authenticated cron-trigger identity can run the complete synchronisation with:

```bash
curl --request POST http://localhost:8989/postcode-reference/v1/synchronise \
  --header "Authorization: Bearer ${ACCESS_TOKEN}"
```

To retry only the database import from the existing blob:

```bash
curl --request POST http://localhost:8989/postcode-reference/v1/import \
  --header "Authorization: Bearer ${ACCESS_TOKEN}"
```

Neither endpoint requires `X-User-Id`. The synchronisation compares the source item ID and modified
timestamp with blob metadata before downloading. It uses ObjectId keyset pagination and retries source
failures with exponential backoff. The import validates `onspdSourceVersion`, `onspdRelease` and
`recordCount` metadata, then atomically replaces the table through PostgreSQL `COPY`. It is safe to
repeat: the database import is still attempted when the blob is current, allowing recovery from a
previous partial run. `ONSPD_BLOB_NAME` can override the default blob name.

The admin address picker continues to prefer OS DPA/LPI results. When OS has no address for a
current large-user postcode, the picker permits manual entry and the saved address uses the ONSPD
coordinates. Public court and location postcode searches also accept terminated postcodes, whether or
not they were large-user. Postcode-only searches prefer full-postcode OS coordinates and fall back to
ONSPD coordinates. Service-area searches use exact ONSPD coordinates when available while retaining
any local authority resolved through the OS sector lookup. If neither source can resolve the postcode,
the existing invalid-postcode response is returned; genuine OS service errors are not suppressed.
The admin picker still requires manual entry for terminated postcodes, using historical ONSPD
coordinates when available.

Successful admin address lookups (`GET /search/address/v1/postcode/{postcode}`) include
`postcodeMetadata: { "largeUser": true, "terminated": false, "manualEntryRequired": false }`, including when `results` is empty.
The `largeUser` and `terminated` flags are independent and both can be true. They reflect the reduced ONSPD postcode reference
data; both are false when no reference matches, rather than independently confirming postcode status.
Classification does not depend on coordinate availability. Other OS data responses omit this metadata.

When neither Places nor the ONSPD reference can resolve an admin postcode, the API checks OS Names
(`/search/names/v1/find`, filtered to `LOCAL_TYPE:Postcode`). Only an exact postcode match with usable
British National Grid geometry permits manual entry; fuzzy matches do not validate a postcode. The
picker then returns empty results with `manualEntryRequired: true`, without classifying the postcode
as a large-user or terminated postcode. The admin frontend explains that the postcode is recognised
but no addresses are available, and offers the existing manual-entry form.

The name `manualEntryRequired` describes the admin action needed after this fallback, rather than
claiming a small-user postcode classification. OS Names does not provide the postcode's user type,
and ordinary small-user postcodes can return Places addresses normally (for example `RG1 2AA`).
The flag covers any postcode accepted through the exact Names fallback, regardless of user type.
It is not a general indicator for every manual-entry case: `largeUser` and `terminated` can also
require manual entry while `manualEntryRequired` remains false.

On manual save, after the existing Places/ONSPD flow, an exact Names match supplies the centre of a
50-metre Places radius search (`DPA,LPI`, `maxresults=1`, BNG input, WGS84 output). Usable coordinates
from the nearby DPA or LPI are stored without changing the manually entered address or postcode. If
no usable nearby coordinates are returned, the API logs a warning and falls back to the postcode
sector (for example `EH2 4`). Service failures remain errors. This fallback applies to court and
service-centre admin address saves; public postcode search behaviour is unchanged.

### Requirements for public frontend after migration changes

When a new migration is applied, the public frontend deployment may need to be restarted to pick up the new changes. This is because the frontend deployment may have cached data or schema information that is no longer valid after the migration.

**If required**, this should be done in a controlled manner that ensures continuous service.

## Contribution workflow (team)

- Branch from `master`.
- Link PR to Jira ticket (ticket key in PR template).
- Update tests/docs with your change.
- Before raising PR, run at least:

```bash
./gradlew test integration
```

For API or behaviour changes, run smoke/functional as relevant.

Also check:

- `.github/PULL_REQUEST_TEMPLATE.md`
- `.github/workflows/ci.yml`
- `.github/workflows/check-duplicate-flyway.yml`

## Troubleshooting

- App fails on unresolved placeholders: check `.env` values are loaded in the same shell/process.
- DB connection refused: ensure `fact-database` is running and `DB_PORT=5999` when app runs on host.
- 401/403 responses: confirm bearer token is valid and role-appropriate.
- Admin endpoint complains about `X-User-Id`: send a valid existing user UUID in the header.

## License

This project is licensed under the MIT License - see [LICENSE](LICENSE).
