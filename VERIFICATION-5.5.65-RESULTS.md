# MarkVault 5.5.65 (514) — verification results

## Regression investigated

The reported configuration was Blue HNSW enabled, Fast ANN (IVF) disabled, all notes scope, AI and reranking off, approximately 277,477 chunks, with HNSW rebuild/delete controls disabled. The controls are disabled while the embedding service is running. Source comparison of 5.5.62, 5.5.63 and 5.5.64 found no change to native HNSW code, the search/index packages, database schema or embedding model format. Two related existing behaviors were reproduced on Android:

1. An unrelated scope preference write emitted the unchanged active model ID and was incorrectly treated as an explicit model selection, restarting stale index maintenance.
2. Existing IVF maintenance ran before the selected HNSW graph. When a newly committed embedding made the existing graph stale, interactive search correctly fell back to exact vector scanning until HNSW was fresh.

5.5.65 deduplicates the model observer, prioritizes the selected HNSW graph's existing incremental synchronization, and keeps the exact fallback for genuine stale/incompatible graphs. The fallback uses the existing ordered native full-precision dot scorer with its scalar alternative, and displays an explicit stale-index timing label. No search scope, ranking, AI/reranker behavior, embedding/index format or library data is reset. Actual new/edited-file indexing and model changes still schedule maintenance.

The user's reported physical-phone 30+ second timing was **not** measured directly. The test reproduces the underlying slow-fallback and unnecessary maintenance mechanisms; it does not prove that these are the only factors in that specific phone/library.

## Actual Android 16 signed test

[Passing exact-artifact verification](https://github.com/tbzmike/markvault/actions/runs/52833583412), original build commit `7513a1d3091a052d47be33da4d49f640ffa2d71a`, verification commit `7b5baf9d5b307dc367d04a90d381c522c68cbc72`.

Synthetic test corpus: 42,000 notes, 277,477 normalized 384-dimensional passages, real installed MiniLM query model, original production native HNSW graph (254,308,991-byte FP16 fixture), 454-cluster synthetic IVF directory for maintenance verification. The existing graph was validated by model, dimension, vector count, watermark, native candidate result and SHA-256; the signed 5.5.64 → 5.5.65 upgrade carried the populated database and persisted graph through unchanged. No production fixture or model assets are included in the shipped APK.

| Measurement | 5.5.64 | 5.5.65 |
|---|---:|---:|
| Clean HNSW, process-cold, same persisted graph after control maintenance | 586 ms | 592 ms |
| Clean HNSW, warm, same persisted graph | 144 ms | 160 ms |
| First 20,000 notes, same graph | 171 ms | 154 ms |
| Remaining notes, same graph | 142 ms | 229 ms |
| Deliberately stale watermark: exact fallback total | 3,843 ms | 2,620 ms |
| Exact full vector scan portion | 3.08 s | 2.24 s |
| Active HNSW graph becomes fresh, during a genuine dual-index synchronization | 13.544 s | 3.398 s |
| Inactive IVF becomes fresh | 10.813 s | 13.226 s |

- The maintenance window before active HNSW was fresh fell by about 75% in this controlled test. An actual HNSW search during the still-running inactive IVF synchronization then took **236 ms** (native graph actually used, no full scan or exhaustive recovery). Both indexes finished current; an actual IVF query also passed.
- Exact fallback is deliberately slower than a valid graph lookup, but it remains accuracy-preserving. Stored result IDs were identical for fallback across the versions, and all clean result IDs and the graph SHA/generation were identical for the same graph across signed upgrade. Model inference, FTS, fusion and other retrieval still run as before.
- Unrelated same-model scope write while stale: service started on 5.5.64, not on 5.5.65. Actual model switch still starts service. Actual new-note indexing event starts and completes maintenance, both index counts 277,478.
- Initial exact 5.5.62 control test on the identical fixture recorded process-cold all 975 ms, warm 265 ms, first 140 ms, remaining 353 ms, stale exact 2,980 ms (full scan 2.62 s). A later run again passed its clean group. Intermittent known cached-preference startup NPEs were independently reproduced in the old 5.5.62/5.5.63 APKs; the 5.5.64 initialization corrections are retained.
- Native host FP32 scalar/native verification: identical bits at 100/384/768/1024 dimensions and 277,477 passages. Host-only arithmetic timing is not full search latency.
- The six previous Android Room identity and index paging, verified automatic updater and local offline WOL/standalone HTML reading tests all passed. Host search/SQLite model isolation, scope, metadata/ownership and WAL integrity gates passed. No physical-phone benchmark was performed.

## Exact artifact identity

- Package: `com.tebogo.markvault`, versionName 5.5.65, versionCode 514.
- APK SHA-256: `1eea455dab52a16a79ac1a0983c50bd600c98f1874e85709bd14c22c3526627c`.
- Source ZIP SHA-256: `75731ad5322ca533fbfa11007d158f60989d7ef3a03ec2c16081d68996eac54f`; exact archive name `source.zip`, CRC verified, 530 entries, no signing key.
- Original certificate SHA-256: `99300a167820a0e427615f31cfff948ef9fa284edf50a966ad6c13892b154e02`.
- The successful verification workflow downloaded and checked the exact candidate built in the earlier stage; there was no APK rebuild for verification or release promotion. User-device performance remains to be confirmed.
