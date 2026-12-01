# Proposta App

REST API that receives loan proposals, stores them in PostgreSQL and publishes them to
RabbitMQ so that other microservices can process them. It is the core service of a
loan-proposal system built with Java and Spring Boot.

## How it works

```
Front-end (proposta-web) --POST /proposta--> proposta-app --> PostgreSQL
                                                  |
                                                  +--> RabbitMQ (exchange proposta-pendente.ex)
                                                            |
                                                            +--> proposta-pendente.ms-analise-credito
                                                            +--> proposta-pendente.ms-notificacao
                                                                       |
                                                                       v
                                                            notificacao (microservice)
```

1. The client sends a proposal to `POST /proposta`.
2. The API maps the request to the `Proposta` / `Usuario` entities (MapStruct) and saves it.
3. The proposal is published to the fanout exchange `proposta-pendente.ex`, which copies it
   to every bound queue (publisher confirms and returns are enabled).
4. Other services consume their own queue. The result comes back through the
   `proposta-concluida.*` queues.

## Related services

- [analisecredito](https://github.com/tmansonetto/analisecredito): credit-analysis microservice.
  It consumes the `proposta-pendente.ms-analise-credito` queue, decides whether the proposal is
  approved or denied and publishes the result to the `proposta-concluida.ex` exchange, which
  this application consumes through `proposta-concluida.ms-proposta`.
- [notificacao](https://github.com/tmansonetto/notificacao): notification microservice.
  It consumes the `proposta-pendente.ms-notificacao` and `proposta-concluida.ms-notificacao`
  queues declared by this application. It is currently in early development.

## Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/proposta` | Creates a proposal and publishes it to RabbitMQ |
| `GET` | `/proposta` | Lists the proposals |

Example request body:

```json
{
  "nome": "Maria",
  "sobrenome": "Silva",
  "telefone": "11999999999",
  "cpf": "12345678900",
  "renda": 5000.0,
  "valorSolicitadoFmt": 20000.0,
  "prazoPagamento": 24
}
```

CORS is enabled for `http://localhost` and `http://localhost:4200`.

## Tech stack

- Java 25
- Spring Boot 4.1.2 (Web MVC, Data JPA, AMQP, WebSocket)
- PostgreSQL
- RabbitMQ
- MapStruct and Lombok
- Maven (wrapper included)

## Prerequisites

- JDK 25
- Docker with Docker Compose (provides PostgreSQL and RabbitMQ, see below)

## Running with Docker Compose

`compose.yaml` defines three services:

| Service | Image | Ports | Notes |
|---|---|---|---|
| `postgres` | `postgres:17` | `5433` -> `5432` | Database `proposta`, user `postgres` |
| `rabbitmq` | `rabbitmq:4-management` | `5672`, `15672` | Management UI at http://localhost:15672 (`guest` / `guest`, local use only) |
| `proposta-app` | built from the `Dockerfile` | `8080` | Starts after `postgres` and `rabbitmq` are healthy |

The host ports match `application.properties`, so the same containers serve the application
whether it runs inside Compose or from your IDE. Data is kept in the named volumes
`postgres-data` and `rabbitmq-data`.

**1. Set the database password.** Compose reads `DB_PASSWORD` from the environment or from a
`.env` file in the project root (`.env` is git-ignored):

```bash
echo DB_PASSWORD=<your-password> > .env
```

**2a. Infrastructure only** (run the application from the IDE or with Maven, see [Running](#running)):

```bash
docker compose up -d postgres rabbitmq
```

**2b. Everything, including the application.** The `Dockerfile` copies the JAR from
`target/`, so build it first:

```bash
./mvnw package
docker compose up -d --build
```

Inside the Compose network the application reaches the other services by name
(`SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/proposta`, `SPRING_RABBITMQ_HOST=rabbitmq`).

Useful commands:

```bash
docker compose ps                     # service status
docker compose logs -f proposta-app   # follow the application logs
docker compose down                   # stop and remove the containers (volumes are kept)
docker compose down -v                # also delete the volumes (database and queues)
```

> The application declares its queues on startup, each one with a dead letter exchange
> (`x-dead-letter-exchange`). RabbitMQ does not allow changing the arguments of an existing
> queue, so if a broker already has these queues without that argument, startup fails with
> `PRECONDITION_FAILED - inequivalent arg 'x-dead-letter-exchange'`. Delete the old queues
> (or run `docker compose down -v`) and start again.

## Configuration

`src/main/resources/application.properties` reads the database password from an
environment variable, so no secret is stored in the repository:

```properties
spring.datasource.url=jdbc:postgresql://localhost:5433/proposta
spring.datasource.username=postgres
spring.datasource.password=${DB_PASSWORD}
```

Set `DB_PASSWORD` before running (in IntelliJ: *Run > Edit Configurations > Environment variables*).

> `spring.jpa.hibernate.ddl-auto=create-drop` recreates the schema on every start and drops it
> on shutdown. Use `update` if you want to keep the data.

## Running

```bash
# Linux / macOS
DB_PASSWORD=<your-password> ./mvnw spring-boot:run

# Windows (PowerShell)
$env:DB_PASSWORD="<your-password>"; .\mvnw.cmd spring-boot:run
```

The API starts on http://localhost:8080.

## Tests

```bash
./mvnw test
```

The tests do not need PostgreSQL or RabbitMQ: the Spring context test runs with the `test`
profile (`src/test/resources/application-test.properties`), which uses an in-memory H2
database and does not connect to the broker on startup.

## Author

Thiago Mansonetto - [github.com/tmansonetto](https://github.com/tmansonetto)
