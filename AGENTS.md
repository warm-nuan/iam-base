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
6. Built-in `admin/123456` (id=1) and the `super_admin` role (skips all permission checks) are protected: cannot be deleted or disabled, the role is never assigned to another account nor removed from the admin, and the admin's password is never reset through the admin API (self-change only). **Nobody grants what they do not hold**: `PrivilegeGuard` rejects role / menu / permission grants that exceed the operator's own grants, and blocks operating on an account holding permissions the operator lacks. Route every new "give someone access" or "change someone's login" operation through it.
7. Passwords use BCrypt; refresh tokens are stored as SHA-256 digests only, rotate on every use (a conditional DELETE — one token yields one session even under concurrent refreshes). `HousekeepingJob` runs daily and purges expired refresh tokens, stale `sys_login_guard` rows and logs past `iam.retention.*`. The audit aspect masks every field whose name contains `password|token|secret|code` whatever the value type, and never serializes servlet request/response arguments; to record a field that is not a credential on one endpoint (e.g. a role `code`), opt in with `@AuditLog(unmasked = "code")` — the default must stay masked.
8. **The backend is only reachable through the reverse proxy.** `docker-compose.yml` binds 8081/3306 to 127.0.0.1 on purpose: direct access bypasses the nginx rate limits and lets the caller forge client IPs. Identity-domain selection, interceptor exclusions and rate-limit locations are all matched on the decoded route — never on the raw request URI prefix (`/api/%61dmin/...` reaches the admin handler without starting with `/api/admin`).
9. Member registration proves phone ownership: `POST /api/member/auth/register` requires the SMS code. Never add a phone/password signup path without it (pre-account hijacking: anyone could register a victim's number with their own password and keep access after the victim's first SMS login).
10. Responses never carry exception details. `GlobalExceptionHandler` maps unexpected exceptions to a fixed message; keep SQL / mapper / framework internals in the server log only.

## Tech stack

| Layer | Choice |
|---|---|
| Backend | Java 21 · Spring Boot 3.4 · MyBatis-Plus 3.5 · MySQL 8 |
| Tokens | nimbus-jose-jwt 10.x (hand-written RS256 `TokenService`; no Spring Security filter chain) |
| Passwords | BCryptPasswordEncoder from spring-security-crypto (the only spring-security dependency) |
| Login hardening | `LoginGuardService` (failure counting, slide CAPTCHA, temporary lockout) + `SlideCaptchaService` |
| Frontend | Vue 3.5 · TypeScript · Vite 8 (Rolldown bundler) · Element Plus · Pinia · vue-router |

## Commands

```bash
# 1. Full stack in Docker (default): MySQL + backend + frontend
docker compose up -d --build
#   frontend: http://localhost        (nginx serving the built SPA, proxying /api and /.well-known)
#   backend:  http://localhost:8081   (health check: /actuator/health)
#   8081 (backend) and 3306 (MySQL) are bound to 127.0.0.1 only — external traffic must go through nginx on port 80.
#   JWT signing keys are bind-mounted from server/config/keys (gitignored) — never baked into images.
#   Logs are dual-channel: stdout via `docker logs` (json-file rotation 50m x 5 in compose) plus a
#   daily-rotated file channel in server/logs/ (14 days, enabled by IAM_LOG_FILE) that survives rebuilds.

# 2. Backend tests
cd server && mvn test
#   unit tests live next to the code under src/test/java; three kinds are scan-based and read files
#   relative to server/ (src/main/java, src/main/resources, ../.gitignore, ../web):
#     - arch/ArchitectureRulesTest turns the red lines into checks (every /api/admin handler is either
#       @RequiresPermission-gated or in the interceptor exclusion list, admin mutations are audited,
#       /api/member never carries @RequiresPermission, permission ids == the ones seeded, ...)
#     - common/MessageBundlesTest keeps the two message bundles in step with the code
#     - common/PasswordStrengthContractTest runs the shared password table for the backend
#   com.iambase.it.* are integration tests: the whole app against a throwaway MySQL 8 container
#   (Testcontainers), covering the minimum acceptance flow, RBAC, member auth, token rotation and the
#   bootstrap (migration + seed). They need a local Docker daemon and the mysql:8.0 image; without
#   Docker they are skipped — a green run on such a machine has NOT exercised any SQL.
# 2b. Frontend tests and type check (neither is part of `npm run build` — run both after touching web/)
cd web && npm test
cd web && npm run typecheck
#   specs live in web/tests (vitest + happy-dom); tests/permissions.spec.ts reads ../server/src/main/java
#   to check that v-perm / hasPerm ids exist in the backend, and skips when that directory is absent.

# 3. Local hot-reload development (database stays in Docker)
docker compose up -d mysql
cd server && SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
cd web && npm install && npm run dev
#   vite serves at 5174 (strict port) and proxies /api and /.well-known to 8081
#   Vite 8 needs Node ^20.19 || >=22.12 (declared in web/package.json "engines"); the web image uses node:22-alpine.
# 4. Continuous integration (.github/workflows/ci.yml) runs all of the above on every push to main, pull request and `v*` tag (and on demand from the Actions tab),
#    and fails if no integration test class reported — the image build skips tests, so CI is the only
#    place that runs them for a change.
```

Minimum acceptance after backend changes: admin login → call `/api/admin/auth/menus` with the token → call `/api/permissions/check` with it (a disabled or password-reset admin must come back `valid:false`). This flow is automated in `it/AcceptanceFlowIntegrationTest`; still run it by hand against the Docker stack before releasing.

Cross-origin access is configured through `iam.cors.allowed-origin-patterns` (default `*`; safe because authentication travels in the `Authorization` header, never a cookie). Narrow it to your own origins for production.

## Conventions

### Docs & commits (open-source repo rules)
- This file (AGENTS.md) is **English-only** — keep it that way.
- `README.md` is the English default, `README.zh-CN.md` the Chinese translation, cross-linked at the top. **Update both when features change.**
- Commit messages default to **English**, conventional-commits style (`feat:` / `fix:` / `docs:` / `refactor:`): one-line summary + optional body. Add every user-visible change to the `Unreleased` section of `CHANGELOG.md`; security reports are handled as described in `SECURITY.md` (never in a public issue).
- The repo carries a repo-level git identity (warm-nuan + GitHub noreply email). Do not switch it back to the global company identity — no company emails in public history.

### Backend
- Unified response `R<T>`: `code=0` success; business failure = `BizException` (HTTP 200 + code 4xx); auth failure = HTTP 401/403 written directly by the interceptor. A disabled account at *login* time is code `403` (a `401` there reads as "session expired" to clients and gets swallowed). Unexpected exceptions return code `500` with a fixed message — never `e.getMessage()`.
- Business messages are localized server-side: throw `BizException(code, zhLiteral, msgKey, args...)` — the Chinese literal is the readable fallback, `msgKey` + MessageFormat args resolve via `messages.properties` (zh default) / `messages_en.properties` in `Messages.resolve()`, called only where responses are written (`GlobalExceptionHandler`, `AuthInterceptor.deny`), per the request's `Accept-Language` (no header ⇒ zh). **Adding a message = pick a key, add the entry to BOTH properties files, keep the literal in code.** Avoid apostrophes in English entries (MessageFormat quoting); durations use `{n,choice,0<minutes|1<hours}` branches with exactly one of hours/minutes non-zero. Bean-validation messages (`@NotBlank` / `@StrongPassword`) are not keyed and stay Chinese.
- Endpoint authorization: `@RequiresPermission("user:list")` on controller methods; add `@AuditLog(module, action)` on mutations. `/api/permissions/check` and `AuthInterceptor` share `AccountGuard`, so disabled / version-bumped tokens are rejected on both paths — keep it that way when adding token entry points.
- Validate every free-text input with `@Size` matching the column width. An over-long value otherwise fails inside the insert: at best the row is silently lost (failed-login log), at worst it surfaced as a 500 with SQL internals.
- Permission identifiers follow `module:action` (`user:create`, `member:unbind`). **Adding a permission point = insert a type-3 button row in `sys_menu` + assign it to roles**; code references the same identifier.
- Entities extend `BaseEntity` (snowflake id + auto-filled `createdAt`); `updatedAt` uses `FieldFill.INSERT_UPDATE` per entity and is overwritten on every entity-based update (the fill handler in `MybatisPlusConfig` must keep using `setFieldValByName`, not `strictUpdateFill`, which only fills null fields and would write the stale value back).
- Pagination: `Pages.of(page, size)` + `PageResult.of()` — `Pages` clamps size to 1..200 (raw `Page.of` treats a negative size as "no limit, whole table"). New tables go into `schema.sql`, idempotent (`CREATE TABLE IF NOT EXISTS`).
- Login hardening applies to **both** domains via `LoginGuardService`, on two axes. *Account axis:* after `iam.login.captcha-after-failures` (default 1) consecutive password failures a slide CAPTCHA is required (codes `4001`/`4002` in `ApiCodes`); after `max-fail-attempts` (default 6) the account locks for `lock-duration` (default **2h**, code `423`), auto-unlocking on expiry. Success, admin unlock (`user:unlock` / `member:unlock`) and password reset clear the counter. Keep the lock short: anyone can trigger it without the password, so a long lock is a denial-of-service against the account's real owner. *Source axis:* an IP with `ip-max-failures` (default 30) failed logins of any kind inside `ip-fail-window` (default 10m) is cut off with code `429` (`ApiCodes.IP_THROTTLED`) — those requests are neither counted nor written to the login log, and the source recovers by itself once the window has passed. The threshold is deliberately far above the account one so that a shared NAT office is not locked out by ordinary typos. Both new login paths must go through `checkAndVerifyCaptcha` / `onPasswordFail`, and must skip the login-log row when `LoginGuardService.isSourceThrottled(e)`. Source counts are in-memory (`SlidingWindows`: reset on restart, per-instance).
- Forced password change on login (both triggers OR-combined into `mustChangePassword=true`): (a) the password still equals `iam.login.default-password` (blank disables that trigger), or (b) `sys_user.must_change_pwd=1` — armed when the password was issued by someone else (user creation, admin reset, seeded admin) and cleared only by self-service change. The console shows an unclosable change-password dialog, and the API enforces it too: while `must_change_pwd=1`, every admin endpoint without `@PasswordChangeExempt` answers code `4003` (`ApiCodes.PASSWORD_CHANGE_REQUIRED`); `SchemaMigrator` adds the column to pre-existing databases idempotently (register future column additions there — schema.sql only covers fresh installs). Self-service endpoints: `PUT /api/admin/auth/profile` (nickname/email/phone, format-validated) and `PUT /api/admin/auth/password` (old password required; revokes other sessions, returns a fresh token pair).
- Admin-domain password strength is enforced by `@StrongPassword` (`common/StrongPassword.java`): 8–32 chars with ≥3 of 4 character classes. It applies to self-change, admin reset and user creation; the member domain deliberately keeps its own policy. `web/src/utils/password.ts` mirrors the same rule on the frontend (`PasswordFields.vue` uses it and surfaces it as a hint line); both sides are checked against one shared table, `web/tests/fixtures/password-strength.json`, so change the rule and the table together.
- Contact-field validation: phone/email are format-checked at every admin-console input (`Formats` constants on the backend, mirrored regex in the frontend forms). Phones are two-tier: without `+` a mainland-CN mobile (`1[3-9]` + 10 digits) is required; international numbers must carry an explicit `+` country code (7–15 digits after `+`). The member domain keeps the CN-mobile pattern because phone is the login identifier there.

### Frontend
- Pages live at `src/views/<module>/index.vue`, mapped 1:1 to the `component` column in `sys_menu` (e.g. `system/user/index`).
- Button-level permission via `v-perm="'user:create'"`; API calls go through `src/api/` — the interceptor handles 401 auto-refresh and exposes business error codes on `error.code`.
- Session end (`authStore.reset()`, also called from `gotoLogin` in `http.ts`) removes the previous account's dynamic routes — a new login in the same tab must not inherit menus or `perms` from the previous one. Responses with code `4003` (forced password change pending) are rejected silently.
- Requests follow permissions: only fire a request the current perms allow. A page's own mount-time list call is safe (routes exist only for bound menus), but cross-permission data — the role dropdown on the user page (`role:list`), the menu tree on the role page (`menu:list`), dashboard stat cards — must be pre-checked with `authStore.hasPerm()`; without the perm, skip the request and hide the dependent button/field. Every 403 toasts globally (`src/api/http.ts`), and an empty dataset must never reach a save dialog (e.g. the role-permission tree) where saving could wipe the role's bindings.
- The backend serializes every `Long` as a string (see `JacksonConfig`): type ids as `string` in the frontend, never `number`. `http.*` calls resolve to the already-unwrapped `R.data` (declared in `src/types/axios.d.ts`); a raw `axios.*` call still returns the full response.
- UI text is bilingual (zh-CN / en-US) via vue-i18n: messages live in `src/i18n/zh-CN.ts` + `src/i18n/en-US.ts` (keep both key-identical). In components use `t('key')`, outside the component tree `i18n.global.t`; never hardcode UI strings in a page. The switcher is `src/components/LangSwitch.vue` (top bar + login page); the choice persists in localStorage (`iam_locale`) and Element Plus locale follows it via `el-config-provider` in `App.vue`.
- Long explanatory copy (how-to guidance, usage notes, "why does this appear" explanations) does not sit on the page: collapse it into a small help icon with `el-tooltip` shown on **hover** (rule synced from bmp-base/eco, 2026-12-09). Keep only decision-relevant text visible (money/status warnings, condensed to one line). Pick the icon by semantics: question mark (`QuestionFilled`, default) when the answer is "how do I do this" — guidance and usage help; ⓘ (`InfoFilled`) when it is "what is this" — definitions and status meaning (mirrors el-alert's info icon). The icon trigger needs an `aria-label`; tooltip copy goes through `t()` like any other UI text. Format the popover with hierarchy — section labels + dividers + secondary body text — instead of a wall of sentences.
- Sidebar / breadcrumb menu names come from `sys_menu.name` and are translated by **route path**: `menuLabel()` (`src/i18n`) looks up `menus['<path>']` in the active locale and falls back to the raw DB name when no entry exists. zh-CN deliberately keeps `menus` empty — the DB name already is the Chinese label, so renaming a menu in 菜单管理 takes effect at once. English needs one line per menu in `en-US.ts` (e.g. `'/system/user': 'Users'`). A menu without an entry simply shows its DB name in both languages, so unregistered new menus degrade gracefully instead of breaking. (The menu-management page itself shows raw DB names on purpose — it edits that data.)
- Adding a page, four steps: create the vue file (all texts via `t()`) → add a menu row (component = relative path) → add the menu's `menus['<path>']` entry to `en-US.ts` → assign it to a role. Do the same for every new dialog/permission point: keys go into both locale files, and the feature is bilingual for free.

### Adding a business module (the standard move after forking)
1. Add `biz_*` tables to `schema.sql`; create a `modules/biz` module (entity / mapper / service / controller).
2. Member-facing endpoints mount under `/api/member/**` (member tokens just work); admin endpoints under `/api/admin/**` with `@RequiresPermission`.
3. Add menu + button permission rows; add the frontend page (i18n keys + `menus['<path>']` in `en-US.ts`); assign to roles.
4. AI services (optional): run a separate Python service, verify member tokens with the JWKS public key, or call `/api/permissions/check`.

## Known boundaries (for contributors / forkers)

- Per-IP rate limiting lives in the nginx layer (`web/nginx.conf`): `/api/admin/auth/login` (20 r/m), the public member auth endpoints (`login/*`, `register`, `sms/send`, 60 r/m) and the CAPTCHA image. The locations are regexes that also cover `;path-parameter` variants — keep them that way, an exact-match location is bypassed by `/api/admin/auth/login;x=1`. It applies to the Docker deployment only; hot-reload dev through the vite proxy bypasses it. Behind an LB/CDN, restore real client IPs with the realip module before relying on it, and make the upstream overwrite (not append) `X-Forwarded-For` — the backend trusts the *last* hop of that header (`ClientIps`). The same file sets the security headers and the content security policy (same-origin scripts, `'unsafe-inline'` for styles only, `data:` images for the CAPTCHA) and serves `index.html` with `Cache-Control: no-cache` — after a rebuild the old entry page must not point at asset hashes that no longer exist. Add headers at `server` level and never combine `add_header` with `expires` inside one location (a location's own `add_header` drops every inherited header). The 429 JSON carries a fixed Chinese `msg` (nginx cannot resolve the backend message bundles) — the only unlocalized business prompt; localize by proxying that branch to the backend if it matters.
- Disabling a member or resetting a member's password revokes their refresh tokens, but member access tokens are stateless and stay valid until expiry (default 12h) — the admin domain bumps `token_version` instead. Shorten `member-access-ttl` if business services cannot tolerate that window.
- The only `SmsProvider` is a mock that logs instead of sending. It writes the plaintext code to the log only when `iam.sms.echo-code=true`; implement a real provider before production use. `SmsCodeService` caps each phone number at `iam.sms.daily-limit` codes per rolling 24h (default 6; the dev profile raises it because its channel is the mock).
- Retention (`iam.retention.*`, days, `0` = keep forever): login logs 180, audit log 730, un-locked `sys_login_guard` rows 30. `HousekeepingJob` applies them once a day (`iam.housekeeping-cron`). Tune or archive first if your compliance rules require longer retention — the audit log is deleted on schedule by default.
- SMS codes, the 60-second resend limit and slide-CAPTCHA challenges are all in-memory (single-instance semantics). For multi-instance deployments swap in Redis implementations of `SmsCodeService` / `SlideCaptchaService` behind the same interfaces.
- `SysMenuService.buildTree` does an O(n²) parent lookup — imperceptible below ~500 menus; switch to a single groupBy beyond that.
- Local default database credentials are for development only. Production must override via `IAM_DB_*` environment variables and use strong secrets.

## Database (local defaults)

`jdbc:mysql://localhost:3306/iam_base`. Override with `IAM_DB_*` environment variables in production.
