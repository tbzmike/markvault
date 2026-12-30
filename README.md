# MarkVault

MarkVault is an Android library and document reader with on-device search, optional semantic models and offline reading. The app supports a local document library, saved searches, PDF/HTML/Markdown reading, and optional model/index management.

## Download

- [Latest signed MarkVault APK](https://github.com/tbzmike/markvault/releases/download/latest/MarkVault.apk)
- [Release page](https://github.com/tbzmike/markvault/releases/tag/latest)
- [Direct source.zip](https://raw.githubusercontent.com/tbzmike/markvault/main/source.zip)

Install over your existing version to preserve your library/settings when the signing certificate matches. Updates use the original release signer; MarkVault does not automatically install updates.

## 5.5.65 (514)

- Fixes unnecessary embedding/index maintenance triggered by unrelated settings and history writes: only actual model changes are handled as model changes.
- Selected Blue HNSW is synchronized before inactive IVF, so valid HNSW searches can resume sooner while the other index is still being maintained.
- Retains accurate exact fallback for stale/incompatible indexes, using the existing exact native scorer and showing the reason in saved Search Timing.
- No reset/reindex, ranking/scope/model/AI policy change, or loss of 5.5.64 offline HTML and startup fixes. Actual Android 16 synthetic-collection tests preserved the existing graph and result IDs across signed upgrade, and confirmed real new-file/model-change maintenance and both search engines. See [verification results](VERIFICATION-5.5.65-RESULTS.md); phone timing is not claimed.

## 5.5.64 (513)

- Saved Watchtower ONLINE LIBRARY (WOL) articles no longer depend on unavailable website stylesheets and JavaScript for readable offline layout. The original saved HTML remains untouched; the reader uses a local article copy with publication metadata, text, links, figures and paragraph anchors.
- Legacy MarkVault snapshots and newly saved WOL article snapshots use the same repair on open, without re-downloading or re-indexing. Refresh reloads the stored reading copy without contacting the original page and preserves its position. Embedded images remain intact; media that was never saved locally may still require internet or opening the original article.
- Corrected two verified cached-preference initialization races on activity recreation without changing semantic search or saved-article dedup settings and behavior.
- The live WebViewer, standalone HTML, MHTML, vault data and automatic updater keep their existing paths. See `CHANGES-5.5.64.md` and the [verification results](VERIFICATION-5.5.64-RESULTS.md).

## 5.5.63 (512)

- Automatic in-app downloads on unmetered internet (default on when unset; an independent Settings toggle). Daily availability checks still respect the user's existing opt-out.
- Android persists and schedules the download job only when a newer stable APK is found and conditions allow. Transfers resume from a private partial file; no always-on downloader or browser redirect.
- SHA-256, expected version, package and original signing certificate verified before installation. Users must explicitly tap Install update and approve Android's installer.
- See `CHANGES-5.5.63.md` inside `source.zip` and [verification results](VERIFICATION-5.5.63-RESULTS.md). Existing data and search/index behavior are preserved.

## 5.5.62 (511)

- Faster IVF index build/sync and bounded article-ID paging during exact search.
- Shared optimized keyword ranking across modes, with existing retrieval and scoring rules.
- Stable note identity and reading state during incremental edits; unchanged content keeps its valid model vectors.
- No forced reindex, database schema migration, new idle service or permission.

See `CHANGES-5.5.62.md` inside `source.zip` and the [verification results](VERIFICATION-5.5.62-RESULTS.md). Host performance benchmarks measure SQLite retrieval, not full semantic inference on a phone.

## Build

The existing GitHub Actions workflow reads the root `source.zip`. Ordinary uploads continue to build and publish `MarkVault.apk`. Release signing uses the repository's protected Actions secrets; no signing key or password appears in the source ZIP. Read `SIGNING.md` inside the archive.
