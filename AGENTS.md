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
- Business messages are localized server-side: throw `BizException(code, zhLiteral, msgKey, args...)` — the Chinese literal is the readable fallback, `msgKey` + MessageFormat args resolve via `messages.properties` (zh default) / `messages_en.properties` in `Messages.resolve()`, called only where responses are written (`GlobalExceptionHandler`, `AuthInterceptor.deny`), per the request's `Accept-Language` (no header ⇒ zh). **Adding a message = pick a key, add the entry to BOTH properties files, keep the literal in code.** Avoid apostrophes in English entries (MessageFormat quoting); durations use `{n,choice,0<minutes|1<hours}` branches with exactly one of hours/minutes non-zero. Bean-validation messages (`@NotBlank` / `@StrongPassword`) are not keyed and stay Chinese.
- Endpoint authorization: `@RequiresPermission("user:list")` on controller methods; add `@AuditLog(module, action)` on mutations.
- Permission identifiers follow `module:action` (`user:create`, `member:unbind`). **Adding a permission point = insert a type-3 button row in `sys_menu` + assign it to roles**; code references the same identifier.
- Entities extend `BaseEntity` (snowflake id + auto-filled `createdAt`); `updatedAt` uses `FieldFill.INSERT_UPDATE` per entity.
- Pagination: `Page.of(page, size)` + `PageResult.of()`. New tables go into `schema.sql`, idempotent (`CREATE TABLE IF NOT EXISTS`).
- Login hardening applies to **both** domains via `LoginGuardService`: after `iam.login.captcha-after-failures` (default 1) consecutive password failures a slide CAPTCHA is required (codes `4001`/`4002` in `ApiCodes`); after `max-fail-attempts` (default 6) the account locks for `lock-duration` (default 24h, code `423`), auto-unlocking on expiry. Success, admin unlock (`user:unlock` / `member:unlock`) and password reset clear the counter.
- Forced password change on login (both triggers OR-combined into `mustChangePassword=true`): (a) the password still equals `iam.login.default-password` (blank disables that trigger), or (b) `sys_user.must_change_pwd=1` — armed when the password was issued by someone else (user creation, admin reset, seeded admin) and cleared only by self-service change. The console shows an unclosable change-password dialog; `SchemaMigrator` adds the column to pre-existing databases idempotently (register future column additions there — schema.sql only covers fresh installs). Self-service endpoints: `PUT /api/admin/auth/profile` (nickname/email/phone, format-validated) and `PUT /api/admin/auth/password` (old password required; revokes other sessions, returns a fresh token pair).
- Admin-domain password strength is enforced by `@StrongPassword` (`common/StrongPassword.java`): 8–32 chars with ≥3 of 4 character classes. It applies to self-change, admin reset and user creation; the member domain deliberately keeps its own policy. `web/src/components/PasswordFields.vue` mirrors the same rule on the frontend and surfaces it as a hint line.
- Contact-field validation: phone/email are format-checked at every admin-console input (`Formats` constants on the backend, mirrored regex in the frontend forms). Phones are two-tier: without `+` a mainland-CN mobile (`1[3-9]` + 10 digits) is required; international numbers must carry an explicit `+` country code (7–15 digits after `+`). The member domain keeps the CN-mobile pattern because phone is the login identifier there.

### Frontend
- Pages live at `src/views/<module>/index.vue`, mapped 1:1 to the `component` column in `sys_menu` (e.g. `system/user/index`).
- Button-level permission via `v-perm="'user:create'"`; API calls go through `src/api/` — the interceptor handles 401 auto-refresh and exposes business error codes on `error.code`.
- Requests follow permissions: only fire a request the current perms allow. A page's own mount-time list call is safe (routes exist only for bound menus), but cross-permission data — the role dropdown on the user page (`role:list`), the menu tree on the role page (`menu:list`), dashboard stat cards — must be pre-checked with `authStore.hasPerm()`; without the perm, skip the request and hide the dependent button/field. Every 403 toasts globally (`src/api/http.ts`), and an empty dataset must never reach a save dialog (e.g. the role-permission tree) where saving could wipe the role's bindings.
- UI text is bilingual (zh-CN / en-US) via vue-i18n: messages live in `src/i18n/zh-CN.ts` + `src/i18n/en-US.ts` (keep both key-identical). In components use `t('key')`, outside the component tree `i18n.global.t`; never hardcode UI strings in a page. The switcher is `src/components/LangSwitch.vue` (top bar + login page); the choice persists in localStorage (`iam_locale`) and Element Plus locale follows it via `el-config-provider` in `App.vue`.
- Sidebar / breadcrumb menu names come from `sys_menu.name` and are translated by **route path**: `menuLabel()` (`src/i18n`) looks up `menus['<path>']` in the active locale and falls back to the raw DB name when no entry exists. zh-CN deliberately keeps `menus` empty — the DB name already is the Chinese label, so renaming a menu in 菜单管理 takes effect at once. English needs one line per menu in `en-US.ts` (e.g. `'/system/user': 'Users'`). A menu without an entry simply shows its DB name in both languages, so unregistered new menus degrade gracefully instead of breaking. (The menu-management page itself shows raw DB names on purpose — it edits that data.)
- Adding a page, four steps: create the vue file (all texts via `t()`) → add a menu row (component = relative path) → add the menu's `menus['<path>']` entry to `en-US.ts` → assign it to a role. Do the same for every new dialog/permission point: keys go into both locale files, and the feature is bilingual for free.

### Adding a business module (the standard move after forking)
1. Add `biz_*` tables to `schema.sql`; create a `modules/biz` module (entity / mapper / service / controller).
2. Member-facing endpoints mount under `/api/member/**` (member tokens just work); admin endpoints under `/api/admin/**` with `@RequiresPermission`.
3. Add menu + button permission rows; add the frontend page (i18n keys + `menus['<path>']` in `en-US.ts`); assign to roles.
4. AI services (optional): run a separate Python service, verify member tokens with the JWKS public key, or call `/api/permissions/check`.

## Known boundaries (for contributors / forkers)

- Per-IP rate limiting on `/api/admin/auth/login` lives in the nginx layer (`web/nginx.conf`) — it applies to the Docker deployment only; hot-reload dev through the vite proxy bypasses it. Behind an LB/CDN, restore real client IPs with the realip module before relying on it. Its 429 JSON also carries a fixed Chinese `msg` (nginx cannot resolve the backend message bundles) — the only unlocalized business prompt; localize by proxying that branch to the backend if it matters.
- SMS codes, the 60-second resend limit and slide-CAPTCHA challenges are all in-memory (single-instance semantics). For multi-instance deployments swap in Redis implementations of `SmsCodeService` / `SlideCaptchaService` behind the same interfaces.
- `SysMenuService.buildTree` does an O(n²) parent lookup — imperceptible below ~500 menus; switch to a single groupBy beyond that.
- Local default database credentials are for development only. Production must override via `IAM_DB_*` environment variables and use strong secrets.

## Database (local defaults)

`jdbc:mysql://localhost:3306/iam_base`. Override with `IAM_DB_*` environment variables in production.
