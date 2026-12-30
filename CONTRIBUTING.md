# Contributing to Shurufa

Thank you for considering a contribution.

## Before opening an issue or pull request

- Search existing issues and pull requests to avoid duplicates.
- Describe the user-visible problem and expected behavior.
- Do not include private user dictionaries, passwords, sync tokens, keystores, or personal input history in reports.
- For keyboard bugs, include the input mode, Android version, app version, editor field type, and reproducible key sequence.

## Development setup

See [docs/BUILDING.md](docs/BUILDING.md) for JDK, Android SDK, Gradle, build, test, and signed release requirements.

## Code changes

- Keep input processing deterministic and avoid blocking the IME main thread.
- Preserve offline-first behavior. Network access must be explicit, documented, and optional where practical.
- Keep user dictionaries and personal learning data on-device unless the user explicitly enables their own sync endpoint.
- Add or update JVM unit tests for dictionary parsing, candidate ranking, input segmentation, and other engine behavior.
- Do not make Compose UI tests a merge blocker unless a change specifically requires them and the test environment is stable.
- Do not add third-party dictionaries, fonts, skins, icons, or other assets without recording source, version, license, attribution, and redistribution terms in [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md).

## Pull requests

A good pull request should include a concise problem statement, implementation summary, tests and results, screenshots for visible UI changes, and any relevant license/notice updates.

## Security reports

Do not publish exploitable vulnerabilities, signing material, API tokens, or private user data in public issues. Use GitHub's private security reporting channel where available.
