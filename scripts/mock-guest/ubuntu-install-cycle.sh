#!/bin/sh
# E4-1-c-4 CP5 하네스 — Ubuntu 설치 phase 의 게스트 HTTP 행동(iPXE · casper · cloud-init)을 curl 로 재연한다.
#   첫 진입 /boot = casper 체인(토큰 트리 · ISO · seed) 또는 준비 중 대기 → 커널 · initrd · ISO(Range) · seed GET
#   → 재PXE ×N = exit(재진입 n/max) → 상한 초과 = FAILED REPXE_LOOP → (운영자 재시도 뒤) 옛 토큰 401
#
# 전제: 앱 기동(INSTALL_TREE_ROOT · PXE_SERVER_BASE_URL) · 게스트 등록(boot-register.sh) · Ubuntu 정의서 할당 · 개시 ·
#       커서 OS_INSTALLING(진단과 RAID 완주 또는 SQL) · 정의서 ISO 는 서버 경로의 ISO 파일로 등록.
# 사용:
#   ubuntu-install-cycle.sh <BASE_URL> <SYSTEM_UUID> <MAC> [mode]
#     mode: serve     (기본) 첫 진입 — 체인이면 커널 · initrd · ISO · seed 확인, 준비 중이면 exit 4
#           preparing 준비 중 대기를 기대한다
#           reentry   재PXE 1회 — exit 스크립트 · 재진입 n/max
#           loop      상한을 넘길 때까지 재PXE — FAILED REPXE_LOOP · 다음 /boot 의 실패 안내
#           token     옛 토큰(OLD_TOKEN_URL, 마지막 서빙의 토큰 URL 접두)으로 seed · 커널 GET — 401 기대
#           boot      /boot 한 번만 보내고 응답을 그대로 보인다
#           complete  (E4-1-c-5) 첫 부팅 완료 보고 재연 — GUEST_TOKEN 필수. 1회 = 200 closed:true, 2회 = 401(HF57, 토큰이 없어졌다)
#           report    완료 보고 한 번만 보낸다(409 · 400 확인용). ROOT_DISK · REPORT_UUID · KERNEL 로 본문 조정
#           failed    (E4-1-c-5) 설치 프로그램 오류 보고 재연 — GUEST_TOKEN 필수, LOG_TAIL 로 본문 조정
#   OS_SETTING_JSON='{"selinux":"","services":[...],"packages":[...],"scriptExitCodes":[0]}' — (E4-1-c-6) 보고에 OS 설정
#     관측값을 싣는다(Ubuntu 는 selinux 를 빈 값으로). 비우면 싣지 않는다(정의서에 OS 설정이 없는 서버의 보고).
#   EXPECT_ABSENT="<문자열>" — iPXE 스크립트 · user-data 어디에도 이 값이 평문으로 없어야 한다(예: 정의서 사용자 비밀번호)
#   PXE_BOOT_AUTH=pxe:<secret> — /boot 첫 접촉 credential. 필수. 나머지는 경로 토큰이라 무관.
set -eu
BASE=$1; UUID=$2; MAC=$3; MODE=${4:-serve}
STATE_DIR="${STATE_DIR:-/tmp/spv-ubuntuinstall-$(printf '%s' "$UUID" | tr -d '-' | tail -c 8)}"
mkdir -p "$STATE_DIR"
FAMILY=ubuntu
REPORT_OS_ID=ubuntu; REPORT_OS_VERSION=24.04; REPORT_OS_PRETTY="Ubuntu 24.04.1 LTS"; REPORT_KERNEL_DEFAULT=6.8.0-41-generic
. "$(dirname "$0")/install-cycle-common.sh"

serve() {
  step "1. 첫 진입 /boot — Ubuntu 설치 체인(casper 커널 · url= ISO · ds=nocloud-net seed) 기대"
  BODY=$(boot); printf '%s\n' "$BODY" | tee "$STATE_DIR/boot.ipxe"
  case "$BODY" in
    *"kernel "*"/api/pxe/v1/ubuntu/"*"/tree/casper/vmlinuz"*) echo "→ OK: 설치 체인 스크립트";;
    *"ubuntu install tree preparing"*) echo "→ PREPARING: 작업 트리를 꺼내는 중 — 잠시 뒤 다시 serve"; exit 4;;
    *"waiting for resources:"*) echo "→ HOLD: 준비도 BLOCKED — 사유는 위 wire 줄"; exit 2;;
    *"ubuntu install FAILED"*) echo "→ FAILED: 서빙 전 실패(트리 사유 · 판 불일치) — 상세 화면 경보 확인"; exit 5;;
    *"os setup in progress"*) echo "→ 이미 서빙됨(STEP_RUNNING) — mode=reentry 로 진행"; exit 3;;
    *) echo "→ FAIL: 기대한 스크립트가 아니다 — 커서가 OS_INSTALLING 인지 확인"; exit 1;;
  esac
  absent_check "$STATE_DIR/boot.ipxe" "iPXE 스크립트"
  TREE=$(printf '%s' "$BODY" | sed -n 's|^kernel \([^ ]*\)/casper/vmlinuz.*|\1|p' | head -1)
  ISO=$(printf '%s' "$BODY" | sed -n 's|.* url=\([^ ]*\) .*|\1|p' | head -1)
  SEED=$(printf '%s' "$BODY" | sed -n 's|.*ds=nocloud-net;s=\([^ ]*\) .*|\1|p' | head -1)
  printf '%s' "${TREE%/tree}" > "$STATE_DIR/token-url"
  echo "tree = $TREE"; echo "iso  = $ISO"; echo "seed = $SEED"

  step "2. seed — meta-data · user-data 200 text/plain, vendor-data 404, 디스크 자리표시자 · by-id · 평문 비밀번호 부재"
  curl -sS -o "$STATE_DIR/meta-data" -w "HTTP %{http_code} %{content_type} ← meta-data\n" "${SEED}meta-data"
  cat "$STATE_DIR/meta-data"
  curl -sS -o "$STATE_DIR/user-data" -w "HTTP %{http_code} %{content_type} ← user-data\n" "${SEED}user-data"
  sed -n '1,30p' "$STATE_DIR/user-data"
  echo "$(code "${SEED}vendor-data") ← vendor-data (404 기대)"
  head -2 "$STATE_DIR/user-data" | grep -q '^autoinstall:$' && echo "→ OK: #cloud-config + autoinstall:" || { echo "→ FAIL: user-data 머리"; exit 1; }
  grep -q '__SPV_OS_DISK__' "$STATE_DIR/user-data" && grep -q 'readlink -f /dev/disk/by-id/wwn-0x' "$STATE_DIR/user-data" \
    && echo "→ OK: 디스크 자리표시자 · by-id 풀이" || { echo "→ FAIL: 디스크 줄 없음"; exit 1; }
  absent_check "$STATE_DIR/user-data" "user-data"

  step "3. 매체 — 커널 · initrd 200, ISO 200 · Range 206, 판별 파일 · 경로 조작 404"
  for f in casper/vmlinuz casper/initrd; do echo "$(code "$TREE/$f") ← tree/$f"; done
  for f in '.disk/info' 'casper/../../etc/passwd'; do echo "$(code "$TREE/$f") ← tree/$f (404 기대)"; done
  echo "$(code "$ISO") ← install.iso"
  echo "Range: $(curl -sS -o /dev/null -w '%{http_code}' -H 'Range: bytes=0-2' "$ISO") ← install.iso bytes=0-2 (206 기대)"
}

token() {
  OLD="${OLD_TOKEN_URL:?OLD_TOKEN_URL=<옛 토큰 URL 접두> 가 필요하다}"
  step "옛 토큰 — seed · 커널 401 기대"
  echo "$(code "$OLD/seed/user-data") ← seed/user-data"
  echo "$(code "$OLD/tree/casper/vmlinuz") ← tree/casper/vmlinuz"
}

case "$MODE" in
  serve) serve;;
  preparing) preparing;;
  reentry) reentry;;
  loop) loop;;
  token) token;;
  boot) step "/boot"; boot; echo;;
  complete) complete;;
  report) step "완료 보고 1회"; report;;
  failed) failed;;
  *) echo "mode: serve | preparing | reentry | loop | token | boot | complete | report | failed"; exit 64;;
esac
