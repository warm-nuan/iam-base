# Security Policy

IAM-Base is an identity and access management base kit: it signs the tokens your business systems trust. Security problems here are worth reporting even when they look small.

## Supported versions

| Version | Supported |
|---|---|
| `main` | yes |
| tagged releases | latest release only |

## Reporting a vulnerability

**Please do not open a public issue for a security problem.**

Use GitHub's private vulnerability reporting on this repository: **Security → Report a vulnerability**. If that tab is unavailable, contact the maintainers privately instead of posting details publicly.

A useful report includes the affected endpoint or component, the exact request that reproduces the problem, the version or commit, and the impact you observed. A proof of concept is welcome; please avoid accessing or modifying data that does not belong to you while researching.

Reports are acknowledged within 3 days. If a fix is warranted it ships in a patch release and the reporter is credited in the release notes unless they prefer otherwise.

## What is especially welcome

- Any way to cross the two identity domains (an admin token accepted by a member endpoint or the other way round)
- Authentication or authorization bypass, privilege escalation through the admin console APIs
- Token forgery, session fixation, refresh-token replay
- Injection (SQL, XSS, template), SSRF, or path traversal
- Ways to enumerate accounts or to lock legitimate users out
- Secrets or signing keys reachable from a release or an image

## Deployment notes

Several protections only hold under the deployment described in the README: the backend must sit behind the reverse proxy (rate limiting and client-IP handling live there), `iam.sms.echo-code` must stay off outside local development, and the bundled SMS channel is a placeholder to be replaced before production use. See "Known boundaries" in [AGENTS.md](AGENTS.md).
