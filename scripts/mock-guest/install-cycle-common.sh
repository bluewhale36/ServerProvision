# shellcheck shell=sh
# E4-1-c-4 — 트리 기반 리눅스 설치(RHEL · Ubuntu) 하네스의 공통 함수. 부르는 스크립트가 BASE · UUID · MAC · STATE_DIR · FAMILY
# (rhel | ubuntu, 게스트 콘솔 문구 "<FAMILY> install …" 의 머리와 보고 창구 /agent/<FAMILY>/…)를 정한 뒤 이 파일을 불러 쓴다.
# 완료 보고 본문의 OS 값은 REPORT_OS_ID · REPORT_OS_VERSION · REPORT_OS_PRETTY · REPORT_KERNEL_DEFAULT 로 계열 스크립트가 정한다.
IP="${MOCK_IP:-192.168.1.160}"; VENDOR="${MOCK_VENDOR:-Giga Computing}"; BOARD="${MOCK_BOARD:-MS03-CE0}"

step() { printf '\n\033[1m== %s ==\033[0m\n' "$1"; }
boot() {
  curl -sS -u "${PXE_BOOT_AUTH:?PXE_BOOT_AUTH=pxe:<secret> 가 필요하다}" -G "$BASE/api/pxe/v1/boot" --data-urlencode "systemUUID=$UUID" --data-urlencode "macAddress=$MAC" \
       --data-urlencode "ipAddress=$IP" --data-urlencode "vendor=$VENDOR" --data-urlencode "boardModel=$BOARD"
}
absent_check() {   # $1 = 파일, $2 = 라벨
  if [ -n "${EXPECT_ABSENT:-}" ] && grep -qF -- "$EXPECT_ABSENT" "$1"; then
    echo "→ FAIL: $2 에 평문 secret 값이 있다"; exit 1
  fi
}
code() {   # $1 = URL → HTTP 상태 코드
  curl -sS -o /dev/null -w '%{http_code}' "$1"
}

preparing() {
  step "첫 진입 /boot — 준비 중 대기 기대"
  BODY=$(boot); echo "$BODY"
  case "$BODY" in
    *"install tree preparing"*) echo "→ OK: 준비 중 대기";;
    *) echo "→ FAIL: 준비 중 대기가 아니다"; exit 1;;
  esac
}

reentry() {
  step "재PXE — 설치 중 재진입 = exit 스크립트(재진입 n/max) 기대"
  BODY=$(boot); echo "$BODY"
  case "$BODY" in
    *"os setup in progress (reentry "*")"*"exit"*) echo "→ OK: exit(로컬 부팅 폴스루)"; return 0;;
    *"$FAMILY install FAILED (REPXE_LOOP)"*) echo "→ FAILED REPXE_LOOP: 재진입 상한 초과"; return 10;;
    *"$FAMILY install FAILED (INSTALL_TIMEOUT)"*) echo "→ FAILED INSTALL_TIMEOUT: 설치 시한 초과"; return 11;;
    *"provisioning FAILED at OS_INSTALLING"*) echo "→ 이미 실패 상태 — 상세 화면에서 재시도"; return 12;;
    *) echo "→ FAIL: 기대한 스크립트가 아니다"; return 1;;
  esac
}

loop() {
  n=0
  while [ "$n" -lt 20 ]; do
    n=$((n + 1))
    rc=0; reentry || rc=$?
    case "$rc" in
      0) continue;;
      10) step "다음 /boot — 실패 안내 기대"; boot; echo; return 0;;
      *) return "$rc";;
    esac
  done
  echo "→ FAIL: 상한에 닿지 않았다"; exit 1
}

report() {   # stdout = 응답 본문, $STATE_DIR/complete.code = HTTP 코드
  OS_SETTING_MEMBER=""
  [ -n "${OS_SETTING_JSON:-}" ] && OS_SETTING_MEMBER=",\"osSetting\":$OS_SETTING_JSON"
  BODY=$(printf '{"osId":"%s","osVersion":"%s","osPrettyName":"%s","kernel":"%s","hostname":"localhost","rootDisk":"%s","systemUuid":"%s"%s}' \
    "$REPORT_OS_ID" "$REPORT_OS_VERSION" "$REPORT_OS_PRETTY" "${KERNEL-$REPORT_KERNEL_DEFAULT}" "${ROOT_DISK:-}" "${REPORT_UUID-$UUID}" "$OS_SETTING_MEMBER")
  curl -sS -o "$STATE_DIR/complete.body" -w '%{http_code}' -X POST "$BASE/api/pxe/v1/agent/$FAMILY/complete" \
    -H "X-Guest-Token: ${GUEST_TOKEN:?GUEST_TOKEN 이 필요하다}" -H "Content-Type: application/json" --data "$BODY" \
    > "$STATE_DIR/complete.code"
  cat "$STATE_DIR/complete.body"; echo
  echo "HTTP $(cat "$STATE_DIR/complete.code")"
}

complete() {
  step "1. 첫 부팅 완료 보고 — 200 closed:true 기대"
  report
  case "$(cat "$STATE_DIR/complete.code")" in
    200) grep -q '"closed":true' "$STATE_DIR/complete.body" && echo "→ OK: 행 닫힘 · 뒷정리 · 커서 전진/종단" || { echo "→ FAIL: closed 가 true 가 아니다"; exit 1; };;
    401) echo "→ 401: 토큰 불일치(GUEST_TOKEN 확인)"; exit 1;;
    409) echo "→ 409: 보고를 받을 상태가 아니다(실패 · 다른 phase · 열린 행 없음)"; exit 1;;
    *) echo "→ FAIL: 기대하지 않은 응답"; exit 1;;
  esac
  # HF57 — 완료 보고를 받아들인 순간 서버가 게스트 토큰을 없앤다. 응답을 잃고 다시 보낸 같은 보고는 인증에서 401 을 받는다.
  step "2. 같은 보고 한 번 더 — 401 기대(완료 보고 뒤 게스트 토큰이 없어졌다)"
  report
  [ "$(cat "$STATE_DIR/complete.code")" = 401 ] && echo "→ OK: 401" || { echo "→ FAIL: 완료 보고 뒤에도 옛 토큰이 통한다"; exit 1; }
}

failed() {   # E4-1-c-5 설치 프로그램 오류 보고 재연(error-commands). LOG_TAIL 로 본문을 바꾼다.
  step "설치 프로그램 오류 보고 — 200 closed:true 기대"
  BODY=$(printf '{"stage":"autoinstall","logTail":"%s"}' "${LOG_TAIL:-curtin: disk not found}")
  curl -sS -o "$STATE_DIR/failed.body" -w '%{http_code}' -X POST "$BASE/api/pxe/v1/agent/$FAMILY/install-failed" \
    -H "X-Guest-Token: ${GUEST_TOKEN:?GUEST_TOKEN 이 필요하다}" -H "Content-Type: application/json" --data "$BODY" \
    > "$STATE_DIR/failed.code"
  cat "$STATE_DIR/failed.body"; echo
  echo "HTTP $(cat "$STATE_DIR/failed.code")"
}
