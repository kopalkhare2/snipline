# Snipline

A URL shortener and analytics dashboard built with Java 17, Spring Boot, PostgreSQL, Redis and Docker. Spring serves the HTML, CSS and JavaScript dashboard directly.

## Features

- Generate a random code or reserve a custom alias for a public HTTPS URL.
- Set a 1-hour, 1-day, 7-day or 30-day lifetime.
- Search and filter links, view click rankings and last visits, and export CSV.
- Isolate recent history with a random browser workspace key. The server stores its SHA-256 hash.
- Reject alias collisions with a PostgreSQL primary key. Index history by workspace and creation time.
- Cache redirect targets with an absolute Redis expiration. On cache misses or Redis errors, read PostgreSQL.
- Count visits asynchronously with a bounded Java executor and atomic SQL updates.

## Run locally

Install Docker Desktop. From the project root on macOS or Linux:

```sh
umask 077
test -e .env || echo "DB_PASSWORD=$(openssl rand -hex 24)" > .env
docker compose up --build -d
docker compose logs -f app
```

Visit http://localhost:8080 after Spring starts. Press Ctrl+C to leave the logs. Stop services with `docker compose down`. Keep the ignored .env file while reusing the database volume. Database and cache ports are internal.

## Verify

With JDK 17+ and Maven installed:

```sh
mvn test
mvn -Dtest=RunningStackIT test
```

The first command runs nine unit tests with a JDBC test double. The second requires the running local stack. It creates an isolated link, checks duplicate rejection and two redirects, then polls for both visits. Check Redis independently with `docker compose exec cache redis-cli DBSIZE` after opening a fresh link.

## HTTP API

Use the same random 32-character lowercase hexadecimal X-Workspace header on both API calls. Treat the key as private. Redirects are public.

| Method | Path | Result |
| --- | --- | --- |
| POST | /api/links | 201 with the newly created link |
| GET | /api/links | Up to 100 latest links in this workspace |
| GET | /{alias} | 302 redirect, 404 unknown, 410 expired |

Example request body:

```json
{"url":"https://example.com/docs","alias":"guide","ttl":604800}
```

Omit the alias for a generated code. Status 409 indicates a conflict and 429 indicates a rate limit. Per-minute quotas per observed network address are 10 creates, 50 list requests and 120 redirects. A reverse proxy may cause users to share a quota.

## Hosting

Push these files at the repository root. The included render.yaml provisions a free Docker web service and a private free PostgreSQL database via a Render Blueprint. Render provides DATABASE_URL automatically. Free Render databases expire in 30 days. For longer-term hosting use a persistent PostgreSQL provider, unset DATABASE_URL and set DB_URL (a JDBC URL such as jdbc:postgresql://HOST:5432/DATABASE?sslmode=require), DB_USER and DB_PASSWORD privately in the hosting dashboard. Never commit secrets. Use an empty dedicated database with table creation rights. Leave REDIS_HOST unset for the container's loopback-only Redis cache. Compose sets it to the internal cache service.

## Scope

This portfolio project limits URL syntax but does not scan destinations for malicious content. Do not shorten confidential links. Expired codes remain reserved. Clicks include previews and repeat visits. Analytics writes are best effort during process shutdown. Clearing browser storage loses access to the dashboard history. Other deployments have separate data.
