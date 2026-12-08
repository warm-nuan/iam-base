# Changelog

Notable, user-visible changes to IAM-Base. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.1.0] - Unreleased

First release.

### Added
- Admin domain (B-end RBAC): users, roles, menus (directory / page / button) and permission points; dynamic menu routing plus `v-perm` button-level permission in the console.
- Member domain (C-end): phone + password registration (requires an SMS code), SMS-code login, WeChat mini-program login; member management (search, disable, reset password, unbind identities, login history).
- Two independent RS256 keypairs, one per identity domain; `GET /.well-known/jwks.json` for local token verification and `POST /api/permissions/check` for services that prefer not to embed keys.
- Refresh-token rotation, self-service profile and password change, forced password change for admin-issued passwords, password strength rules.
- Login hardening: failure counting, slide CAPTCHA, temporary account lockout (2h), per-source rate limiting.
- Bilingual console (简体中文 / English) with server-side localized business messages.
- Audit log with masking of sensitive request fields; admin and member login logs with query pages.
- nginx edge rate limiting, security headers and a content security policy for the Docker deployment.

[Unreleased]: https://github.com/warm-nuan/iam-base/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/warm-nuan/iam-base/releases/tag/v0.1.0
