# Security Policy

## Reporting a vulnerability

Shurufa / MyIME is a personal, self-hosted Android input method. If you find a
security issue, please report it responsibly:

1. Use [GitHub Issues](https://github.com/ztesfyfi/shurufa-Android/issues) with
   the `security` label, or contact the maintainer directly through GitHub.
2. Do **not** include private user dictionaries, sync tokens, keystores, or
   personal input history in your report.

## Scope

- The Android app under `app/` (IME service, dictionaries, settings).
- The Cloudflare Worker code under `cloudflare-sync/` used for personal data
  sync.
- Build scripts under `scripts/` and `tests/`.

## What is out of scope

- Vulnerabilities that require a malicious user-provided dictionary, skin, or
  keystore file to be deliberately imported by the user.
- Issues in third-party dictionary data sources (see
  [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md)).

## Security expectations for deployment

- The Cloudflare sync Worker is deployed by each user to their **own**
  Cloudflare account. Configure a strong `SYNC_TOKEN` and restrict access
  before exposing the Worker publicly.
- Never commit keystore files, tokens, or personal dictionary data to the
  repository. CI injects signing material through GitHub Actions Secrets.
