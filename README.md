# IAM-Base

**English** | [简体中文](README.zh-CN.md)

An IAM (identity & access management) base kit with frontend and backend — one codebase, two ways to use it: **fork it as the starting point of your business system**, or **deploy it standalone** and let your services depend on its API.

Designed for admin consoles of all kinds: enterprise back offices, ERP, game / mini-program backends.

## Features

**Admin domain (B-end RBAC)**
- Users, roles, menus (directory / page / button) and permission points management
- Dynamic menu routing plus `v-perm` button-level permission on the frontend
- Password reset revokes sessions; disabling an account takes effect immediately (token versioning)
- Refresh-token rotation; audit log with automatic masking of sensitive request fields
- Login hardening: failed-attempt counting, slide-CAPTCHA challenge, temporary account lockout
- Admin login log (username / IP / user-agent / fail reason, kept for failed attempts too) and query pages for both audit and login logs

**Member domain (C-end auth)**
- Phone + password registration/login, SMS-code login, WeChat mini-program login (pluggable identity binding)
- Member management: search, disable, reset password, unbind identities, login history

**Integration surface**
- RS256 dual keypairs: admin and member tokens are isolated at the cryptographic level — one can never pass the other's endpoints
- `GET /.well-known/jwks.json`: external services (e.g. a Python agent service) verify tokens locally, no per-request callback
- `POST /api/permissions/check`: lightweight permission query for services that prefer not to embed keys

## Quick Start

Prerequisites: Docker.

```bash
# All in one: MySQL + backend + frontend (schema and seed data are created automatically)
docker compose up -d --build

# Frontend  http://localhost        (admin console, nginx-served)
# Backend   http://localhost:8081   (health: /actuator/health)
```

Default administrator: `admin / 123456` — change it immediately after first login.

JWT signing keys live in `server/config/keys/` (gitignored) and are bind-mounted into the container, so existing tokens survive image rebuilds. For production set `IAM_DB_*` environment variables and keep `TZ=Asia/Shanghai`. Logs are dual-channel: `docker logs` (stdout, rotated by the json-file driver) plus a daily-rotated file channel mounted at `server/logs/` keeping 14 days, so history survives container rebuilds.

Prefer hot-reload development? Keep only MySQL in Docker and run the rest locally:

```bash
docker compose up -d mysql
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
cd web && npm install && npm run dev   # http://localhost:5174
```

Under the `dev` profile the SMS code is echoed in the response of `/api/member/auth/sms/send` for local testing. Never enable this in production.

## Tech Stack

| Side | Stack |
|---|---|
| Backend | Java 21 · Spring Boot 3.4 · MyBatis-Plus · MySQL 8 · nimbus-jose-jwt |
| Frontend | Vue 3 · TypeScript · Vite · Element Plus · Pinia |

## Building on IAM-Base

- **Fork & embed** — business code goes into `modules/biz` with `biz_`-prefixed tables; member-facing APIs mount under `/api/member/**`, admin APIs under `/api/admin/**` with `@RequiresPermission`
- **Standalone** — keep IAM-Base running on its own; services in any language verify JWTs against the JWKS endpoint or call `/api/permissions/check`
- **AI / agent features** — run a separate Python service and verify member tokens with the published public key; the base never constrains your business language

Full conventions (architecture rules, module layout, step-by-step guide for adding a business module) are in [AGENTS.md](AGENTS.md).

## License

[MIT](LICENSE)
