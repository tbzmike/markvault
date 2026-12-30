#!/usr/bin/env bash
set -euo pipefail
adb install -g exact62/MarkVault.apk
adb install -t project/app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
run_test(){
  local method="$1" label="$2"
  adb logcat -c
  adb shell am instrument -w -r -e class "com.tebogo.markvault.HnswRegressionDiagnostic#$method" com.tebogo.markvault.test/androidx.test.runner.AndroidJUnitRunner | tee "$label.txt"
  adb logcat -d -s HnswRegression MarkVaultPerf MarkVaultAccuracy HnswIndex EmbeddingService MarkVault AndroidRuntime > "$label.log"
  cat "$label.log"
  grep -F 'OK (1 test)' "$label.txt"
  ! grep -E 'FAILURES|Process crashed' "$label.txt"
  adb shell am force-stop com.tebogo.markvault
}
run_test seed seed
for version in 62 63 64; do
  if [ "$version" != 62 ]; then adb install -r -g exact$version/MarkVault.apk; fi
  run_test cleanQueries "clean-$version"
  run_test staleQueries "stale-$version"
done
run_test maintenanceOrder "maintenance-64"
# The maintenance test intentionally creates new graph generation only for
# its synthetic delta. Capture post-maintenance ranking on this exact graph.
run_test cleanQueries "clean-64-after-maintenance"
adb install -r -g project/app/build/outputs/apk/release/app-release.apk
run_test cleanQueries "clean-patched"
run_test staleQueries "stale-patched"
run_test maintenanceOrder "maintenance-patched"
