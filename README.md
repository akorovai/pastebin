# Pastebin

[![CI](https://github.com/akorovai/pastebin/actions/workflows/ci.yml/badge.svg)](https://github.com/akorovai/pastebin/actions/workflows/ci.yml)

A service for sharing text through short links. The author chooses when a post expires. After that the link stops working, and a week later the text is deleted.

**Stack:** Java 21 · Spring Boot 3.3 · Spring Cloud (Gateway, Config, Eureka, OpenFeign) · PostgreSQL · Redis · Kafka · Amazon S3 · Docker · Kubernetes

## Architecture

```mermaid
flowchart LR
    client([Client]) --> gateway

    subgraph services[Services]
        gateway["Gateway<br/>checks the JWT"]
        auth["Auth<br/>accounts and tokens"]
        post["Post<br/>content and ranking"]
        hash["Hash generator<br/>links and expiry"]
    end

    subgraph platform[Platform]
        config["Config server"]
        discovery["Eureka"]
    end

    gateway --> auth
    gateway --> post
    post -->|OpenFeign| hash
    hash -->|expired hashes| kafka{{Kafka}}
    kafka --> post

    auth --> pg[(PostgreSQL)]
    hash --> pg
    auth --> redis[(Redis)]
    post --> redis
    hash --> redis
    post --> s3[(Amazon S3)]

    services -.-> platform
```

| Service | Port | Responsibility | Storage |
|---|---|---|---|
| `gateway` | 8222 | The only public entry point. Validates the JWT and passes the user ID on | - |
| `authentication` | 8010 | Registration, login, JWT issuing | PostgreSQL `users`, Redis |
| `post` | 8020 | Stores the text, serves posts, ranks them by views | S3, Redis |
| `hash-generator` | 8030 | Issues unique links, owns post metadata and expiry | PostgreSQL `posts`, Redis |
| `config` | 8888 | Shared configuration | - |
| `discovery` | 8761 | Service registry | - |

## How it works

### Creating a post

```mermaid
sequenceDiagram
    actor User
    participant G as Gateway
    participant P as Post
    participant H as Hash generator
    participant R as Redis
    participant S as S3

    User->>G: POST /api/posts with a JWT
    G->>G: Validate the token
    G->>P: Forward with X-User-Id
    P->>H: Request a link
    H->>R: Take a hash from the pool
    H->>H: Save the metadata in PostgreSQL
    H-->>P: Hash
    P->>S: Upload the text as {hash}.txt
    P->>R: Cache the post until it expires
    P-->>User: Hash and a 5-minute download URL
```

Hashes are generated ahead of time and kept in a Redis pool of 100, so creating a post does not wait for one.

### Life of a post

```mermaid
stateDiagram-v2
    [*] --> Active: created
    Active --> Inactive: expiry time reached (checked every second)
    Inactive --> Deleted: one week later (checked every minute)
    Deleted --> [*]

    note right of Inactive
        The link no longer works
    end note
    note right of Deleted
        The hash goes through Kafka and
        the text is removed from S3 and Redis
    end note
```

## API

All requests go through the gateway. Everything except `/api/auth` needs an `Authorization: Bearer <token>` header.

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/auth/register` | Create an account |
| `POST` | `/api/auth/login` | Get a token |
| `POST` | `/api/posts` | Create a post |
| `GET` | `/api/posts/{hash}` | Read a post |
| `GET` | `/api/posts/rating` | Up to 100 most viewed posts |

Ready-made requests are in [`requests.http`](requests.http).

## Run on Kubernetes

You need Docker, `kubectl` and a local cluster. The example uses [kind](https://kind.sigs.k8s.io/).

```bash
kind create cluster --name pastebin
scripts/build-images.sh
for s in config discovery auth hash-generator post gateway; do
  kind load docker-image "pastebin/$s-service:local" --name pastebin
done

cp k8s/overlays/local/secrets.env.example k8s/overlays/local/secrets.env   # then fill it in
kubectl apply -k k8s/overlays/local
kubectl -n pastebin wait --for=condition=Available deployment --all --timeout=10m
kubectl -n pastebin port-forward svc/gateway-service 8222:8222
```

The API is now on `http://localhost:8222`. Creating posts needs AWS credentials and an existing S3 bucket; set its name and region in [`configmap.yaml`](k8s/base/configmap.yaml).

```mermaid
flowchart TB
    ingress[Ingress] --> gw

    subgraph ns[Namespace: pastebin]
        gw["gateway-service<br/>1-4 pods, HPA"]
        post["post-service<br/>1-4 pods, HPA"]
        auth["auth-service"]
        hash["hash-generator-service<br/>exactly 1 pod"]
        config["config-service"]
        disc["discovery-service"]
        pg[("postgres<br/>StatefulSet, 1 Gi volume")]
        redis[("redis-users<br/>redis-hash<br/>redis-posts")]
        kafka{{"kafka<br/>KRaft, single node"}}
        cm[/"ConfigMap and Secret"/]
    end

    gw --> auth & post
    post --> hash
    auth & hash --> pg
    auth & post & hash --> redis
    hash --> kafka --> post
    cm -.-> gw & auth & post & hash
```

Memory requested from the cluster, about 3 GiB in total:

```mermaid
xychart-beta
    title "Memory requests, MiB"
    x-axis ["6 Java services", "Kafka", "PostgreSQL", "3 x Redis"]
    y-axis "MiB" 0 --> 2500
    bar [2304, 512, 128, 96]
```

- Application containers run as a non-root user with a read-only file system and no Linux capabilities.
- Startup, liveness and readiness probes use Spring Boot Actuator.
- `hash-generator-service` stays at one replica because its scheduled expiry jobs have no distributed lock.
- PostgreSQL, Redis and Kafka are single instances meant for a demo cluster. Use managed services in production.
- The autoscalers need [metrics-server](https://github.com/kubernetes-sigs/metrics-server).

## Run locally

You need JDK 21, Maven and Docker.

```bash
cp .env.example .env          # then fill it in
docker compose up -d          # PostgreSQL, Redis, Kafka
set -a; source .env; set +a

(cd services/config && mvn spring-boot:run)      # first, in its own terminal
(cd services/discovery && mvn spring-boot:run)   # second
# then authentication, hash-generator, post and gateway in any order
```

## Configuration

Secrets come only from environment variables; nothing secret is stored in the repository.

| Variable | Used by | Description |
|---|---|---|
| `POSTGRES_PASSWORD` | authentication, hash-generator | Database password |
| `JWT_SECRET_KEY` | authentication, gateway | Base64 key, for example from `openssl rand -base64 48` |
| `AWS_ACCESS_KEY`, `AWS_SECRET_KEY` | post | S3 credentials |
| `AWS_REGION`, `S3_BUCKET_NAME` | post | Bucket location |

Hosts and ports have local defaults in [`services/config/src/main/resources/configs`](services/config/src/main/resources/configs).
