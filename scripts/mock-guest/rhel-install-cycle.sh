#!/bin/sh
# E4-1-b-4-2 · b-5 CP5 하네스 — RHEL 설치 phase 의 게스트 HTTP 행동(iPXE · anaconda · 첫 부팅 보고)을 curl 로 재연한다.
#   첫 진입 /boot = 설치 체인(토큰 트리 URL · ks.cfg) 또는 준비 중 대기 → ks.cfg · 트리 파일 GET → 재PXE ×N = exit(재진입 n/max)
#   → 상한 초과 = FAILED REPXE_LOOP → 다음 /boot = 실패 안내 → (운영자 재시도 뒤) 새 토큰 · 옛 토큰 401
#
# 전제: 앱 기동(INSTALL_TREE_ROOT · PXE_SERVER_BASE_URL) · 게스트 등록(boot-register.sh) · RHEL 정의서 할당 · 개시 ·
#       진단과 RAID 완주(또는 SQL 로 커서 OS_INSTALLING) · 정의서 ISO 는 서버 경로(파일 또는 디렉터리)로 등록.
# 사용:
#   rhel-install-cycle.sh <BASE_URL> <SYSTEM_UUID> <MAC> [mode]
#     mode: serve     (기본) 첫 진입 — 설치 체인이면 ks.cfg · 트리 파일 확인, 준비 중이면 exit 4
#           preparing 준비 중 대기를 기대한다(트리를 푸는 중)
#           reentry   재PXE 1회 — exit 스크립트 · 재진입 n/max
#           loop      상한을 넘길 때까지 재PXE — FAILED REPXE_LOOP · 다음 /boot 의 실패 안내
#           token     옛 토큰(OLD_TOKEN_URL 환경변수, 마지막 서빙의 토큰 URL 접두)으로 ks.cfg · 트리 GET — 401 기대
#           boot      /boot 한 번만 보내고 응답을 그대로 보인다(대기 사유 · 실패 안내 확인용)
#           complete  (E4-1-b-5) 설치된 OS 의 첫 부팅 완료 보고 재연 — GUEST_TOKEN 필수. 1회 = 200 closed:true, 2회 = 401(HF57, 토큰이 없어졌다)
#           report    완료 보고 한 번만 보내고 응답을 그대로 보인다(409 · 400 확인용)
#   GUEST_TOKEN="<hex>" — complete · report 모드의 X-Guest-Token(guest_server.guest_token). 값은 문서에 적지 않는다.
#   ROOT_DISK · REPORT_UUID · KERNEL — 보고 본문 조정(기본: ROOT_DISK 빈 값 · REPORT_UUID=<SYSTEM_UUID> · KERNEL=5.14.0-503.14.1.el9_5.x86_64).
#     ROOT_DISK 를 서빙 디스크와 다르게 · REPORT_UUID 를 다른 값으로 · 둘 다 빈 값으로 두면 카드의 불일치 · 미보고를 볼 수 있다.
#   OS_SETTING_JSON='{"selinux":"enforcing","services":[...],"packages":[...],"scriptExitCodes":[0]}' — (E4-1-b-7) 보고에 OS 설정
#     관측값을 싣는다. 비우면 싣지 않는다(정의서에 OS 설정이 없는 서버의 보고).
#   EXPECT_ABSENT="<문자열>" — iPXE 스크립트 · ks.cfg 어디에도 이 값이 평문으로 없어야 한다(예: 정의서의 root 비밀번호)
#   PXE_BOOT_AUTH=pxe:<secret> — /boot 첫 접촉 credential. 필수. ks.cfg · 트리는 경로 토큰이라 무관.
set -eu
BASE=$1; UUID=$2; MAC=$3; MODE=${4:-serve}
STATE_DIR="${STATE_DIR:-/tmp/spv-rhelinstall-$(printf '%s' "$UUID" | tr -d '-' | tail -c 8)}"
mkdir -p "$STATE_DIR"
FAMILY=rhel
REPORT_OS_ID=rocky; REPORT_OS_VERSION=9.5; REPORT_OS_PRETTY="Rocky Linux 9.5 (Blue Onyx)"; REPORT_KERNEL_DEFAULT=5.14.0-503.14.1.el9_5.x86_64
. "$(dirname "$0")/install-cycle-common.sh"   # step · boot · absent_check · code · preparing · reentry · loop (E4-1-c-4)

serve() {
  step "1. 첫 진입 /boot — RHEL 설치 체인(토큰 트리 URL · ks.cfg) 기대"
  BODY=$(boot); printf '%s\n' "$BODY" | tee "$STATE_DIR/boot.ipxe"
  case "$BODY" in
    *"kernel "*"/api/pxe/v1/rhel/"*"/tree/images/pxeboot/vmlinuz"*) echo "→ OK: 설치 체인 스크립트";;
    *"rhel install tree preparing"*) echo "→ PREPARING: 설치 트리를 푸는 중 — 잠시 뒤 다시 serve"; exit 4;;
    *"waiting for resources:"*) echo "→ HOLD: 준비도 BLOCKED — 사유는 위 wire 줄"; exit 2;;
    *"rhel install FAILED"*) echo "→ FAILED: 서빙 전 실패(트리 사유 · 버전 불일치) — 상세 화면 경보 확인"; exit 5;;
    *"os setup in progress"*) echo "→ 이미 서빙됨(STEP_RUNNING) — mode=reentry 로 진행"; exit 3;;
    *) echo "→ FAIL: 기대한 스크립트가 아니다 — 커서가 OS_INSTALLING 인지 확인"; exit 1;;
  esac
  absent_check "$STATE_DIR/boot.ipxe" "iPXE 스크립트"
  TREE=$(printf '%s' "$BODY" | sed -n 's|.*inst\.repo=\([^ ]*\).*|\1|p' | head -1)
  KS=$(printf '%s' "$BODY" | sed -n 's|.*inst\.ks=\([^ ]*\).*|\1|p' | head -1)
  printf '%s' "${TREE%/tree}" > "$STATE_DIR/token-url"
  echo "tree = $TREE"; echo "ks   = $KS"

  step "2. ks.cfg — 200 text/plain · url 이 토큰 트리 · 대상 디스크 by-id · 평문 비밀번호 부재"
  curl -sS -o "$STATE_DIR/ks.cfg" -w "HTTP %{http_code} %{content_type}\n" "$KS"
  sed -n '1,40p' "$STATE_DIR/ks.cfg"
  grep -q "^url --url=$TREE$" "$STATE_DIR/ks.cfg" && echo "→ OK: url = 토큰 트리" || { echo "→ FAIL: url 이 토큰 트리가 아니다"; exit 1; }
  grep -q "ignoredisk --only-use=disk/by-id/wwn-0x" "$STATE_DIR/ks.cfg" && echo "→ OK: 대상 디스크 by-id" || { echo "→ FAIL: 대상 디스크 줄 없음"; exit 1; }
  absent_check "$STATE_DIR/ks.cfg" "ks.cfg"

  step "3. 트리 파일 — 트리 설명서 · 커널 · 초기 램디스크 · BaseOS 색인 200, 경로 조작 · 숨김 · 없는 파일 404"
  for f in .treeinfo images/pxeboot/vmlinuz images/pxeboot/initrd.img BaseOS/repodata/repomd.xml; do
    echo "$(code "$TREE/$f") ← $f"
  done
  for f in 'BaseOS/../../etc/passwd' '.provision.json' 'images/missing.img'; do
    echo "$(code "$TREE/$f") ← $f (404 기대)"
  done
  echo "Range: $(curl -sS -o /dev/null -w '%{http_code}' -H 'Range: bytes=0-2' "$TREE/images/pxeboot/vmlinuz") ← vmlinuz bytes=0-2 (206 기대)"
}

token() {
  OLD="${OLD_TOKEN_URL:?OLD_TOKEN_URL=<옛 토큰 URL 접두> 가 필요하다}"
  step "옛 토큰 — ks.cfg · 트리 401 기대"
  echo "$(code "$OLD/ks.cfg") ← ks.cfg"
  echo "$(code "$OLD/tree/.treeinfo") ← tree/.treeinfo"
}

case "$MODE" in
  serve) serve;;
  complete) complete;;
  report) step "완료 보고 1회"; report;;
  preparing) preparing;;
  reentry) reentry;;
  loop) loop;;
  token) token;;
  boot) step "/boot"; boot; echo;;
  *) echo "mode: serve | preparing | reentry | loop | token | boot | complete | report"; exit 64;;
esac
