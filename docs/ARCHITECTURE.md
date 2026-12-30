# Shurufa / MyIME Architecture

## Product identity

Shurufa is the repository and project name. MyIME is the current Android application name. The project is an offline-first Android input method.

## Runtime layers

### 1. Android IME integration

The Android input method service owns keyboard lifecycle, receives editor metadata, manages composing state, renders keyboard and candidate UI, and commits text through Android's InputConnection.

Platform-facing code should remain responsible for Android lifecycle and editor interactions. Candidate computation should not block the main thread; UI updates and InputConnection operations must be applied on the appropriate thread.

### 2. Input and composition state

The input service coordinates active input mode, composing text, cursor/edit state, candidate selection, paging, and commit behavior. Changes to this state must invalidate stale asynchronous candidate results so old queries cannot overwrite newer input.

### 3. Dictionary and candidate engine

The dictionary layer loads offline TSV assets and exposes lookup operations for supported input modes. Candidate generation and ranking are separate concerns:

- Parsing and segmentation determine which codes and word boundaries match.
- Match quality distinguishes exact, prefix, and fallback/fuzzy matches.
- Ranking combines match quality, dictionary weight, user learning, and other bounded signals.
- User-created words and learned frequency data remain separate from immutable bundled dictionaries.

Changes to ranking or parsing should be covered by JVM regression tests with fixed input/candidate expectations.

### 4. Input modes

The application includes full/short pinyin, nine-key pinyin, Xiahe double pinyin, 86 Wubi, stroke input, U-mode decomposition, English, numbers, and symbols. Handwriting recognition is intentionally not part of the product.

### 5. Personal data

User dictionaries, learned frequency, clipboard-related data, and preferences are application-local data. They must not be added to source control or uploaded without an explicit user-configured feature.

### 6. Optional Cloudflare sync

The optional sync Worker is deployed and configured by each user. The Android client communicates with the user's HTTPS endpoint using a configured token. Sync behavior, conflict resolution, and encryption guarantees must be documented accurately; do not describe server-side storage as end-to-end encrypted unless client-side encryption is implemented and verified.

## Dictionary asset pipeline

- Source dictionaries and generated TSV assets are distinct.
- Generator scripts and pinned upstream versions are documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- Every generated or bundled third-party dataset must have a traceable source, version, license, attribution, and redistribution assessment.
- A public download URL alone is not evidence of redistribution permission.

## Testing

- JVM unit tests are the primary automated regression layer for dictionary parsing, candidate ranking, segmentation, and pure engine logic.
- Python tests validate dictionary generation and data conversion.
- Android build workflows verify that the app compiles.
- Manual device testing remains necessary for IME lifecycle, editor compatibility, key responsiveness, accessibility, and process recovery.
