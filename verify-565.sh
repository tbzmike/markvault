#!/usr/bin/env bash
set -euo pipefail
adb install -g exact62/MarkVault.apk
adb install -t project/app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb shell svc wifi disable
adb shell svc data disable
run_test(){
  local method="$1" label="$2"; shift 2
  adb logcat -c
  adb shell am instrument -w -r "$@" -e class "com.tebogo.markvault.HnswRegressionDiagnostic#$method" com.tebogo.markvault.test/androidx.test.runner.AndroidJUnitRunner | tee "$label.txt"
  adb logcat -d -s HnswRegression MarkVaultPerf MarkVaultAccuracy HnswIndex EmbeddingService MarkVault AndroidRuntime > "$label.log"
  cat "$label.log"
  grep -F 'OK (1 test)' "$label.txt"
  if grep -E 'FAILURES|Process crashed' "$label.txt"; then return 1; fi
  adb shell am force-stop com.tebogo.markvault
}
run_test seed seed
run_test cleanQueries clean-62
run_test staleQueries stale-62
adb install -r -g exact64/MarkVault.apk
run_test cleanQueries clean-64
run_test staleQueries stale-64
run_test activeModelPreferenceEvents preference-64 -e expectDedup false
run_test maintenanceOrder maintenance-64
run_test cleanQueries clean-64-after-maintenance
adb install -r -g MarkVault.apk
run_test cleanQueries clean-65
run_test staleQueries stale-65
run_test maintenanceOrder maintenance-65
run_test activeModelPreferenceEvents preference-65 -e expectDedup true
# Clear the isolated emulator's synthetic 42k-note fixture ONLY, not a user
# device or existing data. The exact signed candidate remains installed.
adb shell am force-stop com.tebogo.markvault
adb shell pm clear com.tebogo.markvault
adb install -r -g MarkVault.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell am instrument -w -r -e class 'com.tebogo.markvault.SearchIndex562Test,com.tebogo.markvault.update.AutomaticUpdate563Test,com.tebogo.markvault.util.OfflineWol564Test' com.tebogo.markvault.test/androidx.test.runner.AndroidJUnitRunner | tee inherited-regression.txt
grep -F 'OK (6 tests)' inherited-regression.txt
if grep -E 'FAILURES|Process crashed' inherited-regression.txt; then exit 1; fi
