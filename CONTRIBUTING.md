# Contributing to Shurufa

Thank you for considering a contribution.

## Product goal and priority

MyIME is a lightweight Android IME optimized for reliable everyday Chinese input. It is not a 1:1 clone of another keyboard.

The primary product metrics are **first-candidate hit rate** and **stable typing feel**. Pixel-level imitation and auxiliary feature expansion must not delay fixes to the primary input path.

Prioritize work in this order:

1. **P0 — Input correctness:** candidate quality and first-screen filtering; space, Enter, and Backspace semantics; user-word learning/clearing consistency; rare-character filtering.
2. **P1 — Typing feel and stability:** keyboard lifecycle without flicker; a quiet typing UI; recoverable dictionary loading; lower coupling in the IME service.
3. **P2 — Supporting features:** cloud sync, skins, U-mode, and optional tools. These must remain optional and must not degrade the primary input path.

Each iteration should focus on one or two measurable typing outcomes rather than expanding several feature areas at once.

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
- For commit behavior, cover composing/non-composing states and editor actions with deterministic regression tests.
- Candidate tests should assert both ordering and exclusion rules; rare-character settings must be verified at candidate assembly/filter time, not only by ranking.
- User dictionary changes must verify that replaced or cleared words disappear from the live dictionary immediately.
- Do not make Compose UI tests a merge blocker unless a change specifically requires them and the test environment is stable.
- Do not add third-party dictionaries, fonts, skins, icons, or other assets without recording source, version, license, attribution, and redistribution terms in [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md).

## Pull requests

A good pull request should include a concise problem statement, implementation summary, tests and results, screenshots for visible UI changes, and any relevant license/notice updates. State clearly whether validation is unit-test, CI, emulator, or physical-device validation; do not imply device validation when none was performed.

## Security reports

Do not publish exploitable vulnerabilities, signing material, API tokens, or private user data in public issues. Use GitHub's private security reporting channel where available.
