# MarkVault 5.5.63 verification results
- Android 16, signed upgrade from public 5.5.62/code511 to 5.5.63/code512: both MainActivity launches reported Status OK.
- Four instrumentation tests passed, including existing Room edit/state and paging regressions, persisted unmetered battery-not-low JobScheduler configuration, signed fixture manifest parsing, partial range resumption and exact SHA-256/package/signature/version verification, native package-install intent, user opt-out, wrong digest and wrong signer rejection.
- Test fixture APK was synthetic, signed only for tests, supplied by injected HTTP connection. Production future-release network transfer and a physical device's actual install UI are not asserted by these fixture tests. No automated installation.
- All inherited host search, indexing, ownership and database integrity gates passed.
- Original signing certificate SHA256: 99300a167820a0e427615f31cfff948ef9fa284edf50a966ad6c13892b154e02.
- APK SHA256: 3358150ab2f55d25903b2b01ccef3e47b62398efad9a7052c4dfea20a0e18fd1.
- Source ZIP SHA256: 21cc5ef7d124b06a8c05c3f21da6c70f3ab6111d2d5af2e3ef3c24c2ccaf1ffb.
- Artifact-only verified CI: https://github.com/tbzmike/markvault/actions/runs/52768923958.
