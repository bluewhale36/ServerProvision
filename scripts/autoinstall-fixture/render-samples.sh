#!/usr/bin/env bash
# E4-1-c-3 CP5 하네스. autoinstall 표본 다섯을 렌더하고(AutoinstallSampleDumpTest) 구조와 early-commands 동작을 검사한다.
# 사용: scripts/autoinstall-fixture/render-samples.sh <증거 디렉터리>
set -euo pipefail
OUT="${1:?증거 디렉터리를 주어야 한다}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
mkdir -p "$OUT/samples"
OUT="$(cd "$OUT" && pwd)"
cd "$ROOT"
AUTOINSTALL_SAMPLES_DIR="$OUT/samples" ./gradlew test -q --tests '*AutoinstallSampleDumpTest' --tests '*UbuntuAutoinstallRendererTest' \
  --tests '*KickstartRendererTest' > "$OUT/gradle.log" 2>&1
cp build/test-results/test/TEST-*UbuntuAutoinstallRendererTest.xml build/test-results/test/TEST-*KickstartRendererTest.xml "$OUT/" 2>/dev/null || true
python3 -I "$ROOT/scripts/autoinstall-fixture/check-samples.py" "$OUT/samples" | tee "$OUT/checks.txt"
