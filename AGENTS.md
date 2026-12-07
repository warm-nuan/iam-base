# AGENTS.md

Project guide for AI coding agents (Claude Code / Codex / Cursor / …). Read this file fully before touching the repository.

## What this is

iam-base is a full-stack **identity & access management base kit**, meant to be forked as the starting point of business systems:

- **Admin domain** (B-end): users / roles / menus / permission points — classic RBAC with dynamic menu routing on the frontend
- **Member domain** (C-end): phone+password / SMS-code / WeChat mini-program login; flat identity (no roles or menus)
- Two usage modes: **fork & embed** (base code + business code in one process) or **standalone deployment** (business systems call its HTTP API and verify JWTs)
- Target scenarios: independent projects, ERP, admin consoles for games / mini-programs

## Architecture red lines (read before coding — violating these is an incident)

1. **The two identity domains are separated cryptographically.** `sys_user` (admins) and `member_user` (members) live in fully separate tables; JWTs are signed with two independent RSA keypairs (kid: `iam-admin` / `iam-member`). See `server/.../security/Domain.java` and `KeyManager.java`.
   - Never merge the domains into one `user` table with a `type` column.
   - Never share a signing key between domains. A service holding only the member public key must fail verification of admin tokens.
2. **The base contains no business logic.** Business code (orders, goods, …) goes into new modules created after forking; never add business fields to `sys_*` / `member_*` tables. Prefix business tables (e.g. `biz_`).
3. **The member domain has no RBAC.** VIP levels / tiers / groups are business attributes — keep them in business tables. Do not add roles or menus for members.
4. **Never commit `server/config/keys/`** (already in .gitignore). A leaked keypair can forge arbitrary tokens.
5. `iam.sms.echo-code` may only be true in the dev profile (echoes SMS codes in responses). Production must keep it false.
6. Built-in `admin/123456` (id=1) and the `super_admin` role (skips all permission checks) are protected: cannot be deleted or disabled.
7. Passwords use BCrypt; refresh tokens are stored as SHA-256 digests only and rotate on every use. The audit aspect masks fields matching `password|token|secret|code` — extend `AuditAspect.SENSITIVE` when introducing new sensitive field names.

## Tech stack

| Layer | Choice |
|---|---|
| Backend | Java 21 · Spring Boot 3.4 · MyBatis-Plus 3.5 · MySQL 8 |
| Tokens | nimbus-jose-jwt (hand-written RS256 `TokenService`; no Spring Security filter chain) |
| Passwords | BCryptPasswordEncoder from spring-security-crypto (the only spring-security dependency) |
| Login hardening | `LoginGuardService` (failure counting, slide CAPTCHA, temporary lockout) + `SlideCaptchaService` |
| Frontend | Vue 3.5 · TypeScript · Vite · Element Plus · Pinia · vue-router |

## Commands

```bash
# 1. Full stack in Docker (default): MySQL + backend + frontend
docker compose up -d --build
#   frontend: http://localhost        (nginx serving the built SPA, proxying /api and /.well-known)
#   backend:  http://localhost:8081   (health check: /actuator/health)
#   JWT signing keys are bind-mounted from server/config/keys (gitignored) — never baked into images.
#   Logs are dual-channel: stdout via `docker logs` (json-file rotation 50m x 5 in compose) plus a
#   daily-rotated file channel in server/logs/ (14 days, enabled by IAM_LOG_FILE) that survives rebuilds.

# 2. Backend tests
cd server && mvn test

# 3. Local hot-reload development (database stays in Docker)
docker compose up -d mysql
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
cd web && npm install && npm run dev
#   vite serves at 5174 (strict port) and proxies /api and /.well-known to 8081
```

Minimum acceptance after backend changes: admin login → call `/api/admin/auth/menus` with the token → call `/api/permissions/check` with it.

## Conventions

### Docs & commits (open-source repo rules)
- This file (AGENTS.md) is **English-only** — keep it that way.
- `README.md` is the English default, `README.zh-CN.md` the Chinese translation, cross-linked at the top. **Update both when features change.**
- Commit messages default to **English**, conventional-commits style (`feat:` / `fix:` / `docs:` / `refactor:`): one-line summary + optional body.
- The repo carries a repo-level git identity (warm-nuan + GitHub noreply email). Do not switch it back to the global company identity — no company emails in public history.

### Backend
- Unified response `R<T>`: `code=0` success; business failure = `BizException` (HTTP 200 + code 4xx); auth failure = HTTP 401/403 written directly by the interceptor.
- Endpoint authorization: `@RequiresPermission("user:list")` on controller methods; add `@AuditLog(module, action)` on mutations.
- Permission identifiers follow `module:action` (`user:create`, `member:unbind`). **Adding a permission point = insert a type-3 button row in `sys_menu` + assign it to roles**; code references the same identifier.
- Entities extend `BaseEntity` (snowflake id + auto-filled `createdAt`); `updatedAt` uses `FieldFill.INSERT_UPDATE` per entity.
- Pagination: `Page.of(page, size)` + `PageResult.of()`. New tables go into `schema.sql`, idempotent (`CREATE TABLE IF NOT EXISTS`).
- Login hardening applies to **both** domains via `LoginGuardService`: after `iam.login.captcha-after-failures` (default 1) consecutive password failures a slide CAPTCHA is required (codes `4001`/`4002` in `ApiCodes`); after `max-fail-attempts` (default 6) the account locks for `lock-duration` (default 24h, code `423`), auto-unlocking on expiry. Success, admin unlock (`user:unlock` / `member:unlock`) and password reset clear the counter.

### Frontend
- Pages live at `src/views/<module>/index.vue`, mapped 1:1 to the `component` column in `sys_menu` (e.g. `system/user/index`).
- Button-level permission via `v-perm="'user:create'"`; API calls go through `src/api/` — the interceptor handles 401 auto-refresh and exposes business error codes on `error.code`.
- Adding a page, three steps: create the vue file → add a menu row (component = relative path) → assign to a role.

### Adding a business module (the standard move after forking)
1. Add `biz_*` tables to `schema.sql`; create a `modules/biz` module (entity / mapper / service / controller).
2. Member-facing endpoints mount under `/api/member/**` (member tokens just work); admin endpoints under `/api/admin/**` with `@RequiresPermission`.
3. Add menu + button permission rows; add the frontend page; assign to roles.
4. AI services (optional): run a separate Python service, verify member tokens with the JWKS public key, or call `/api/permissions/check`.

## Known boundaries (for contributors / forkers)

- SMS codes, the 60-second resend limit and slide-CAPTCHA challenges are all in-memory (single-instance semantics). For multi-instance deployments swap in Redis implementations of `SmsCodeService` / `SlideCaptchaService` behind the same interfaces.
- `SysMenuService.buildTree` does an O(n²) parent lookup — imperceptible below ~500 menus; switch to a single groupBy beyond that.
- Local default database credentials are for development only. Production must override via `IAM_DB_*` environment variables and use strong secrets.

## Database (local defaults)

`jdbc:mysql://localhost:3306/iam_base`. Override with `IAM_DB_*` environment variables in production.
