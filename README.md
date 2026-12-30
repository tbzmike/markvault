# MarkVault

MarkVault is an Android library and document reader with on-device search, optional semantic models and offline reading. The app supports a local document library, saved searches, PDF/HTML/Markdown reading, and optional model/index management.

## Download

- [Latest signed MarkVault APK](https://github.com/tbzmike/markvault/releases/download/latest/MarkVault.apk)
- [Release page](https://github.com/tbzmike/markvault/releases/tag/latest)
- [Source ZIP](https://github.com/tbzmike/markvault/blob/main/source.zip)

Install over your existing version to preserve your library/settings when the signing certificate matches. Updates use the original release signer; MarkVault does not automatically install updates.

## 5.5.62 (511)

- Faster IVF index build/sync and bounded article-ID paging during exact search.
- Shared optimized keyword ranking across modes, with existing retrieval and scoring rules.
- Stable note identity and reading state during incremental edits; unchanged content keeps its valid model vectors.
- No forced reindex, database schema migration, new idle service or permission.

See `CHANGES-5.5.62.md` inside `source.zip` and the [verification results](VERIFICATION-5.5.62-RESULTS.md). Host performance benchmarks measure SQLite retrieval, not full semantic inference on a phone.

## Build

The existing GitHub Actions workflow reads the root `source.zip`. Ordinary uploads continue to build and publish `MarkVault.apk`. Release signing uses the repository's protected Actions secrets; no signing key or password appears in the source ZIP. Read `SIGNING.md` inside the archive.
