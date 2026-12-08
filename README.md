# IAM-Base

**English** | [简体中文](README.zh-CN.md)

An IAM (identity & access management) base kit with frontend and backend — one codebase, two ways to use it: **fork it as the starting point of your business system**, or **deploy it standalone** and let your services depend on its API.

Designed for admin consoles of all kinds: enterprise back offices, ERP, game / mini-program backends.

## Screenshots

**Login** — the dark login card, language switcher remembered per browser:

![Login page](docs/images/login.png)

**Workbench** — sidebar menus generated dynamically from RBAC, dark console theme out of the box:

![Workbench](docs/images/dashboard.png)

## Features

**Admin domain (B-end RBAC)**
- Users, roles, menus (directory / page / button) and permission points management
- Dynamic menu routing plus `v-perm` button-level permission on the frontend
- Bilingual (简体中文 / English): the console via vue-i18n — pages, dialogs, messages and sidebar menu names all switch, language switcher in the top bar and on the login page, choice remembered per browser; backend business messages resolve from `messages*.properties` per the request's `Accept-Language`, so API consumers get localized prompts too
- Password reset revokes sessions; disabling an account takes effect immediately (token versioning)
- Self-service profile & password change from the top-right user menu (old password required; other sessions are revoked, the current one is re-issued seamlessly; contact fields format-validated)
- Forced password change: login while still on the default password (`iam.login.default-password`) or on an admin-issued initial password (creation / admin reset) returns `mustChangePassword=true` and shows an unclosable dialog until the user sets their own password; the API enforces it too — every other admin endpoint answers code `4003` until then
- No self-escalation: the `super_admin` role belongs to the built-in admin alone (never assigned elsewhere, never removed, and the admin's password can only be changed by the admin); nobody grants permissions they do not hold, or operates on an account holding more than they do
- Admin-domain password strength (`@StrongPassword`): 8–32 chars with at least 3 of 4 character classes, enforced on self-change / admin reset / user creation and surfaced as a hint in the UI
- Refresh-token rotation; audit log with automatic masking of sensitive request fields, with a configurable retention period
- nginx edge with per-IP rate limiting, security headers and a content security policy
- Login hardening on two axes: per account (failure counting, slide-CAPTCHA challenge, a 2-hour lockout) and per source IP (a source that keeps failing is cut off for a while)
- Admin login log (username / IP / user-agent / fail reason, kept for failed attempts too) and query pages for both audit and login logs

**Member domain (C-end auth)**
- Phone + password registration/login (registration requires the SMS code, proving ownership of the number), SMS-code login, WeChat mini-program login (pluggable identity binding)
- Member management: search, disable, reset password, unbind identities, login history

**Integration surface**
- RS256 dual keypairs: admin and member tokens are isolated at the cryptographic level — one can never pass the other's endpoints
- `GET /.well-known/jwks.json`: external services (e.g. a Python agent service) verify tokens locally, no per-request callback
- `POST /api/permissions/check`: lightweight permission query for services that prefer not to embed keys — same account-status checks as the console, so disabled or password-reset accounts are rejected

## Quick Start

Prerequisites: Docker.

```bash
# All in one: MySQL + backend + frontend (schema and seed data are created automatically)
docker compose up -d --build

# Frontend  http://localhost        (admin console, nginx-served)
# Backend   http://localhost:8081   (health: /actuator/health)
```

Default administrator: `admin / 123456` — change it immediately after first login.

JWT signing keys live in `server/config/keys/` (gitignored) and are bind-mounted into the container, so existing tokens survive image rebuilds. For production set `IAM_DB_*` environment variables and keep `TZ=Asia/Shanghai`. The nginx layer rate-limits per IP (admin login `/api/admin/auth/login`, the public member auth endpoints and the CAPTCHA image; excess requests get a 429 + JSON body; thresholds and notes live in `web/nginx.conf` — behind an LB/CDN restore the real client IP with the realip module first, and have the upstream overwrite rather than append `X-Forwarded-For`). Ports 8081 (backend) and 3306 (MySQL) are bound to the loopback interface on purpose: the backend must be reached through nginx, or the rate limits are bypassed and client IPs can be forged. Logs are dual-channel: `docker logs` (stdout, rotated by the json-file driver) plus a daily-rotated file channel mounted at `server/logs/` keeping 14 days, so history survives container rebuilds.

Prefer hot-reload development? Keep only MySQL in Docker and run the rest locally:

```bash
docker compose up -d mysql
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
cd web && npm install && npm run dev   # http://localhost:5174
```

The hot-reload setup needs Node `^20.19 || >=22.12` (Vite 8).

### Tests

```bash
cd server && mvn test            # unit tests + integration tests
cd web && npm test               # frontend (vitest)
cd web && npm run typecheck      # not part of the build — run it after touching web/
```

The backend integration tests start a throwaway MySQL 8 container through Testcontainers, so they need a local Docker daemon; without one they are skipped and only the unit tests run.

[GitHub Actions](.github/workflows/ci.yml) runs all of these on every push to `main`, every pull request and every `v*` tag, and fails if the integration tests did not run.

Under the `dev` profile the SMS code is echoed in the response of `/api/member/auth/sms/send` for local testing. Never enable this in production. The bundled SMS channel is a placeholder (no real messages, log only, code not logged by default) — implement `SmsProvider` before going live. Each phone number gets at most 6 codes per 24 hours (`iam.sms.daily-limit`; relaxed under the `dev` profile).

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

## Security

Found a vulnerability? Please report it privately — see [SECURITY.md](SECURITY.md). User-visible changes are listed in [CHANGELOG.md](CHANGELOG.md).

## License

[MIT](LICENSE)
