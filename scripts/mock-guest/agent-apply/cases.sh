#!/bin/sh
# 집행 번역 케이스 — 가짜 storcli64 · sas3ircu 가 받은 인자를 기록한다. 계열 판별(detect_raid_family)과 보고(report_step)는
# 이 검증의 관심 밖이라 대체한다 — 판별은 agent-detect 하네스가 따로 덮는다. run-in-busybox.sh 가 컨테이너 안에서 돌린다.
# D1 = R17-1(RAID10 스팬), H = HF49(파괴 정책에서 기존 볼륨을 지우기 전에 빠른 초기화).
set -u
T=/t; BIN=$T/bin; mkdir -p $BIN
# 가짜 storcli 는 볼륨 목록을 /t/vds 에 기억한다(한 줄 = "DG/VD 레벨 … 이름"). 생성은 줄을 더하고 삭제는 비운다.
#   /t/init_fail  이 있으면 기존 볼륨의 초기화를 거절한다.
#   /t/del_reject 의 숫자만큼 삭제를 거절한다(부를 때마다 하나 줄어든다. 99 이상이면 줄지 않는다 = 계속 거절).
#   /t/init_progress 의 숫자만큼 show init 이 '진행 중' 으로 답한다(부를 때마다 하나 줄어든다. 99 이상이면 줄지 않는다).
#   /t/init_unreadable 이 있으면 show init 이 진행 표시 없이 답한다(다른 판의 출력을 흉내).
cat > $BIN/storcli64 <<'M'
#!/bin/sh
echo "$*" >> /t/storcli.log
case "$*" in
  "/c0/vall show") cat /t/vds 2>/dev/null ;;
  "/c0/vall del force")
    N=$(cat /t/del_reject 2>/dev/null || echo 0)
    if [ "$N" -gt 0 ]; then
      [ "$N" -lt 99 ] && echo $((N - 1)) > /t/del_reject
      echo "Status = Failure"; echo "Description = initialization in progress (fake)"
    elif [ -s /t/vds ]; then : > /t/vds; echo "Status = Success"
    else echo "Status = Failure"; echo "Description = No VD's have been configured (fake)"
    fi ;;
  *" stop bgi") echo "Status = Failure"; echo "Description = BGI is not in progress (fake)" ;;
  *" show init")
    N=$(cat /t/init_progress 2>/dev/null || echo 0)
    if [ -f /t/init_unreadable ]; then echo "Status = Success"
    elif [ "$N" -gt 0 ]; then
      [ "$N" -lt 99 ] && echo $((N - 1)) > /t/init_progress
      echo " 0 INIT 40 In progress 1 Seconds"
    else echo " 0 INIT - Not in progress -"; fi ;;
  *" start init force"|*" start init full force")
    if [ -f /t/init_fail ]; then echo "Status = Failure"; echo "Description = Start FGI not possible (fake)"
    else echo "Status = Success"; fi ;;
  *"add vd "*)
    if [ -s /t/vds ] && [ -f /t/add_needs_empty ]; then
      echo "Status = Failure"; echo "Description = drives are in use (fake)"
    else
      NAME=$(printf '%s' "$*" | sed -n 's/.*name=\([^ ]*\).*/\1/p')
      LV=$(printf '%s' "$*" | sed -n 's/.*type=\([^ ]*\).*/\1/p' | tr 'a-z' 'A-Z')
      NUM=$((239 - $(wc -l < /t/vds | tr -d ' ')))
      echo "0/$NUM $LV Optl RW Yes RWBD - ON 893.75 GB $NAME" >> /t/vds
      echo "Status = Success"
    fi ;;
  *) echo "Status = Success" ;;
esac
M
cat > $BIN/sas3ircu <<'M'
#!/bin/sh
cat >/dev/null   # 확인 질문의 답(YES · NO)을 삼킨다
echo "$*" >> /t/sas3ircu.log
echo "SAS3IRCU: Command completed successfully."
M
chmod +x $BIN/*; export PATH=$BIN:$PATH
. /t/agent-funcs.sh
FAMILY_FAKE=MEGARAID
detect_raid_family() { FAMILY=$FAMILY_FAKE; return 0; }
report_step() { echo "$1 $2 $3" >> /t/report.log; return 1; }   # 1 = 응답 없음 — 지시 처리로 넘어가지 않게
export RAID_DEL_RETRY_SECONDS=0 RAID_INIT_WAIT_SECONDS=0   # 기다림의 간격을 두지 않는다(진단 이미지의 기본은 5 초)

PASS=0; FAIL=0
check() { if [ "$2" = "$3" ]; then PASS=$((PASS+1)); echo "ok   $1"; else FAIL=$((FAIL+1)); echo "FAIL $1 — 기대 [$3] 실제 [$2]"; fi; }
reset_fake() { : > /t/storcli.log; : > /t/sas3ircu.log; : > /t/report.log; : > /t/vds; rm -f /t/init_fail /t/del_reject /t/add_needs_empty /t/init_progress /t/init_unreadable; FAMILY_FAKE=MEGARAID; }
two_old_vds() { printf '0/0 RAID1 Optl RW Yes RWBD - ON 893.75 GB oldOS\n1/1 RAID5 Optl RW Yes RWBD - ON 2.181 TB oldData\n' > /t/vds; }
run() { do_raid_apply "$1" >/dev/null 2>&1; }
line_of() { grep -n -- "$1" /t/storcli.log | head -1 | cut -d: -f1; }   # 그 명령이 처음 나온 줄 번호(없으면 빈 값)
count_of() { grep -c -- "$1" /t/storcli.log; }
status_of() { cut -d' ' -f2 /t/report.log | head -1; }
log_text() { sed -n 's/.*"log_b64":"\([^"]*\)".*/\1/p' /t/report.log | head -1 | base64 -d 2>/dev/null; }

# 변수 이름은 agent 함수의 전역(VD · NAME · LEVEL 등)과 겹치지 않게 둔다 — 겹치면 첫 실행이 덮어쓴다.
# 서버 직렬화(RaidApplyPayload · record 선언 순) 그대로 — 2026-10-11 샌드박스 A4 checkin 원문과 같은 모양
VDOPS='"setOps":["autobgi=on","accesspolicy=rw"],"init":"none"'
DRV='"raidDrivers":"mpt3sas=MPT_IR megaraid_sas=MEGARAID"'
BODY4='{"directive":"RAID_APPLY","serverName":null,"raidApply":{"deleteExisting":false,"volumes":[{"name":"spvR1V1","level":"RAID10","slots":["252:0","252:1","252:2","252:3","252:4","252:5","252:6","252:7"],"createOpts":"wb ra direct strip=256 pdcache=default pdperarray=4",'$VDOPS'},{"name":"spvR2V1","level":"RAID1","slots":["252:8","252:9"],"createOpts":"wb ra direct strip=256 pdcache=default",'$VDOPS'}],"jbod":[]},'$DRV'}'
reset_fake; run "$BODY4"
ADD10=$(grep 'add vd type=raid10' /t/storcli.log)
check "D1-1 RAID10 add vd 에 pdperarray 가 정확히 한 번" "$(printf '%s' "$ADD10" | grep -o 'pdperarray=' | wc -l | tr -d ' ')" "1"
check "D1-2 그 값은 서버 createOpts 의 4" "$(printf '%s' "$ADD10" | grep -o 'pdperarray=[0-9]*')" "pdperarray=4"
check "D1-3 RAID1 add vd 에는 pdperarray 없음" "$(grep 'add vd type=raid1 ' /t/storcli.log | grep -c pdperarray)" "0"
check "D1-4 집행 성공 보고(SUCCEEDED)" "$(status_of)" "SUCCEEDED"

# 옛 서버(R17-1 이전 jar)가 pdperarray 없이 보낸 RAID10 — 새 agent 는 덧붙이지 않는다(storcli 자동 선택). 배포는 jar · AGENT 동시 교체.
BODYOLD='{"directive":"RAID_APPLY","serverName":null,"raidApply":{"deleteExisting":false,"volumes":[{"name":"spvR1V1","level":"RAID10","slots":["252:0","252:1","252:2","252:3"],"createOpts":"wb ra direct strip=256 pdcache=default",'$VDOPS'}],"jbod":[]},'$DRV'}'
reset_fake; run "$BODYOLD"
check "D1-5 옛 서버 payload 의 RAID10 도 add vd 는 실행된다" "$(count_of 'add vd type=raid10')" "1"
check "D1-6 그 add vd 에 agent 가 pdperarray 를 덧붙이지 않는다" "$(grep 'add vd type=raid10' /t/storcli.log | grep -c pdperarray)" "0"

# ── HF49 — 파괴 정책이면 기존 볼륨을 지우기 전에 빠른 초기화한다 ─────────────────
vol() { printf '{"name":"%s","level":"RAID1","slots":["252:0","252:1"],"createOpts":"wb ra direct strip=256 pdcache=default","setOps":["autobgi=on"],"init":"%s"}' "$1" "$2"; }
body() { printf '{"directive":"RAID_APPLY","serverName":null,"raidApply":{"deleteExisting":%s,"volumes":[%s],"jbod":[]},%s}' "$1" "$2" "$DRV"; }

reset_fake; two_old_vds; run "$(body true "$(vol spvR1V1 none)")"
check "H-A1a 기존 볼륨 0: stop bgi 가 start init 보다 먼저" "$([ "$(line_of '^/c0/v0 stop bgi$')" -lt "$(line_of '^/c0/v0 start init force$')" ] && echo 예)" "예"
check "H-A1b 기존 볼륨 1 도 stop bgi 다음 start init" "$([ "$(line_of '^/c0/v1 stop bgi$')" -lt "$(line_of '^/c0/v1 start init force$')" ] && echo 예)" "예"
check "H-A1c 두 볼륨의 초기화가 모두 삭제보다 먼저" "$([ "$(line_of '^/c0/v0 start init force$')" -lt "$(line_of '^/c0/vall del force$')" ] && [ "$(line_of '^/c0/v1 start init force$')" -lt "$(line_of '^/c0/vall del force$')" ] && echo 예)" "예"
check "H-A1d 삭제가 생성보다 먼저" "$([ "$(line_of '^/c0/vall del force$')" -lt "$(line_of 'add vd type=raid1')" ] && echo 예)" "예"
check "H-A1e 삭제는 한 번(거절이 없으면 다시 지우지 않는다)" "$(count_of '^/c0/vall del force$')" "1"
check "H-A1f 성공 보고" "$(status_of)" "SUCCEEDED"
check "H-A2 기존 볼륨의 초기화에 full 이 없다" "$(count_of 'start init full')" "0"
check "H-A4a 새 볼륨의 init 이 none 이면 생성 뒤 초기화가 없다(초기화는 기존 볼륨 둘뿐)" "$(count_of 'start init')" "2"
check "H-A5a 집행 로그에 읽은 볼륨 목록이 남는다" "$(log_text | grep -c 'oldOS')" "1"
check "H-A5b 초기화가 진행 중이 아니면 볼륨마다 한 번만 묻고 기다리지 않는다" "$(count_of ' show init$') $(log_text | grep -c '기다림')" "2 0"

# 번호가 239 부터 내려가는 칩의 볼륨 셋 — 번호를 0 부터 센다고 가정하면 틀린다
reset_fake; printf '0/239 RAID1 Optl RW Yes RWBD - ON 893.75 GB oldA\n1/238 RAID5 Optl RW Yes RWBD - ON 2.181 TB oldB\n2/237 RAID0 Optl RW Yes RWBD - ON 1.090 TB oldC\n' > /t/vds
run "$(body true "$(vol spvR1V1 none)")"
check "H-A6a 기존 볼륨의 실제 번호(239 · 238 · 237)로 초기화한다" "$(grep ' start init force$' /t/storcli.log | tr '\n' '|')" "/c0/v239 start init force|/c0/v238 start init force|/c0/v237 start init force|"
check "H-A6b 없는 번호(v0 · v1 · v2)로는 명령을 내지 않는다" "$(grep -c '^/c0/v[012] ' /t/storcli.log)" "0"
check "H-A6c 세 볼륨의 초기화가 모두 삭제보다 먼저" "$([ "$(line_of '^/c0/v237 start init force$')" -lt "$(line_of '^/c0/vall del force$')" ] && [ "$(line_of '^/c0/v239 start init force$')" -lt "$(line_of '^/c0/vall del force$')" ] && echo 예)" "예"

# 초기화가 끝나기 전에 지우지 않는다 — 진행 중이라고 답하는 동안 기다린다
reset_fake; printf '0/0 RAID1 Optl RW Yes RWBD - ON 893.75 GB oldOS\n' > /t/vds; echo 2 > /t/init_progress
run "$(body true "$(vol spvR1V1 none)")"
check "H-A7a 진행 중이 두 번이면 세 번 묻고 그 뒤에 지운다" "$(count_of '^/c0/v0 show init$') $([ "$(grep -n '^/c0/v0 show init$' /t/storcli.log | tail -1 | cut -d: -f1)" -lt "$(line_of '^/c0/vall del force$')" ] && echo 예)" "3 예"
check "H-A7b 기다린 사실이 집행 로그에 남는다" "$(log_text | grep -c '/c0/v0 초기화가 끝나기를 2 번 기다림')" "1"
reset_fake; printf '0/0 RAID1 Optl RW Yes RWBD - ON 893.75 GB oldOS\n' > /t/vds; echo 99 > /t/init_progress
RAID_INIT_WAIT_RETRIES=3 run "$(body true "$(vol spvR1V1 none)")"
check "H-A7c 계속 진행 중이면 정해진 횟수(3)만 묻고 기다린 뒤 지운다(끝없이 돌지 않는다)" "$(count_of '^/c0/v0 show init$') $(count_of '^/c0/vall del force$') $(status_of)" "3 1 SUCCEEDED"
check "H-A7e 다 기다리고도 진행 중이면 로그가 끝났다고 말하지 않는다" "$(log_text | grep -c '/c0/v0 초기화가 3 번 기다려도 진행 중이라 그대로 넘어감') $(log_text | grep -c '끝나기를')" "1 0"
reset_fake; printf '0/0 RAID1 Optl RW Yes RWBD - ON 893.75 GB oldOS\n' > /t/vds; touch /t/init_unreadable
run "$(body true "$(vol spvR1V1 none)")"
check "H-A7d 진행 표시를 읽지 못하면 기다리지 않고 지운다" "$(count_of '^/c0/v0 show init$') $(status_of)" "1 SUCCEEDED"

# 기다림의 기본값 — 사례는 간격 0 으로 돌리므로 기본값은 글자로 고정한다(실제 기다림은 CP5 가 시간으로 잰다)
check "H-B5 기본값: 다시 지우기 12 번 · 5 초, 초기화 기다림 6 번 · 5 초(볼륨마다 30 초까지)" "$(grep -o 'RAID_DEL_RETRIES:-12\|RAID_DEL_RETRY_SECONDS:-5\|RAID_INIT_WAIT_RETRIES:-6\|RAID_INIT_WAIT_SECONDS:-5' /t/agent-funcs.sh | sort -u | wc -l | tr -d ' ') $(grep -o 'RAID_[A-Z_]*:-[0-9]*' /t/agent-funcs.sh | sort -u | wc -l | tr -d ' ')" "4 4"

reset_fake; run "$(body true "$(vol spvR1V1 none)")"
check "H-A3a 기존 볼륨이 없으면 초기화 명령이 없다" "$(count_of 'start init')$(count_of 'stop bgi')" "00"
check "H-A3b 그래도 삭제는 한 번 부르고(종전과 같다) 생성이 성공한다" "$(count_of '^/c0/vall del force$') $(status_of)" "1 SUCCEEDED"

reset_fake; two_old_vds; run "$(body true "$(vol spvR1V1 fast)")"
check "H-A4b 새 볼륨의 init 이 fast 면 생성 뒤에 그 볼륨을 초기화한다" "$([ "$(line_of 'add vd type=raid1')" -lt "$(line_of '^/c0/v239 start init force$')" ] && echo 예)" "예"
reset_fake; run "$(body false "$(vol spvR1V1 full)")"
check "H-A4c 새 볼륨의 init 이 full 이면 full 로 초기화한다" "$(count_of '^/c0/v239 start init full force$')" "1"

reset_fake; two_old_vds; run "$(body false "$(vol spvR1V1 none)")"
check "H-B1 보존 정책: stop bgi · 기존 볼륨의 start init · del 이 없다" "$(count_of 'stop bgi')$(count_of 'start init')$(count_of 'del force')" "000"

reset_fake; two_old_vds; touch /t/init_fail; run "$(body true "$(vol spvR1V1 none)")"
check "H-B2a 초기화가 거절돼도 지우고 만든다" "$(count_of '^/c0/vall del force$') $(count_of 'add vd type=raid1')" "1 1"
check "H-B2b 성공으로 보고한다" "$(status_of)" "SUCCEEDED"
check "H-B2c 집행 로그에 거절 출력이 남는다" "$(log_text | grep -c 'Start FGI not possible')" "2"
check "H-B2d 초기화가 거절된 볼륨은 끝나기를 묻지 않는다" "$(count_of ' show init$')" "0"

# 목록을 읽지 못한 경우 — 초기화를 건너뛰지만 그 사실이 로그에 남아야 한다
reset_fake; mv $BIN/storcli64 $BIN/storcli64.real
cat > $BIN/storcli64 <<'M'
#!/bin/sh
case "$*" in "/c0/vall show") echo "$*" >> /t/storcli.log; echo "Status = Failure"; echo "Description = controller busy (fake)" ;; *) exec /t/bin/storcli64.real "$@" ;; esac
M
chmod +x $BIN/storcli64
run "$(body true "$(vol spvR1V1 none)")"
check "H-B6a 목록을 읽지 못하면 초기화 명령이 없다" "$(count_of 'start init')" "0"
check "H-B6b 읽지 못한 출력이 집행 로그의 첫 명령에 남는다" "$(log_text | sed -n '1,3p' | tr '\n' '|')" "\$ storcli64 /c0/vall show|Status = Failure|Description = controller busy (fake)|"
mv $BIN/storcli64.real $BIN/storcli64

reset_fake; two_old_vds; echo 2 > /t/del_reject; run "$(body true "$(vol spvR1V1 none)")"
check "H-B3a 삭제가 두 번 거절되면 세 번째에 지운다(삭제 3 회)" "$(count_of '^/c0/vall del force$')" "3"
check "H-B3b 그 뒤 생성하고 성공한다" "$(count_of 'add vd type=raid1') $(status_of)" "1 SUCCEEDED"

reset_fake; two_old_vds; echo 99 > /t/del_reject; touch /t/add_needs_empty
RAID_DEL_RETRIES=3 run "$(body true "$(vol spvR1V1 none)")"
check "H-B4a 삭제가 계속 거절되면 정해진 횟수만 다시 지운다(처음 1 + 다시 3)" "$(count_of '^/c0/vall del force$')" "4"
check "H-B4b 생성이 거절돼 실패로 보고한다" "$(status_of)" "FAILED"
check "H-B4c 실패 사유에 거절된 생성 명령이 있다" "$(grep -c 'CREATE_REJECTED' /t/report.log)" "1"

reset_fake; FAMILY_FAKE=MPT_IR; run "$(body true "$(vol spvR1V1 none)")"
check "H-C1a IR 계열: delete 다음 create" "$(tr '\n' '|' < /t/sas3ircu.log)" "0 delete|0 create RAID1 MAX 252:0 252:1 spvR1V1|"
check "H-C1b IR 계열: storcli 를 부르지 않는다" "$(wc -l < /t/storcli.log | tr -d ' ')" "0"

echo "--- storcli 인자 원문(파괴 정책 · 기존 볼륨 둘 · 새 볼륨 init none) ---"
reset_fake; two_old_vds; run "$(body true "$(vol spvR1V1 none)")"; cat /t/storcli.log
echo "결과: 통과 $PASS · 실패 $FAIL"
[ "$FAIL" = 0 ]
