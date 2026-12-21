#version=RHEL8
url --url=http://pxe.example/api/pxe/v1/rhel/TOKEN/tree
text
lang en_US.UTF-8
keyboard --xlayouts='us'
network --bootproto=dhcp --activate
firstboot --disable
timezone Asia/Seoul
ignoredisk --only-use=disk/by-id/wwn-0x5000c500a1b2c3d4
zerombr
clearpart --all --initlabel --drives=disk/by-id/wwn-0x5000c500a1b2c3d4
part /boot/efi --fstype=efi --size=600 --ondisk=disk/by-id/wwn-0x5000c500a1b2c3d4
part /boot --fstype=xfs --size=1024 --ondisk=disk/by-id/wwn-0x5000c500a1b2c3d4
part swap --fstype=swap --size=8192 --ondisk=disk/by-id/wwn-0x5000c500a1b2c3d4
part / --fstype=xfs --size=1 --grow --ondisk=disk/by-id/wwn-0x5000c500a1b2c3d4
part /var --fstype=xfs --size=51200 --ondisk=disk/by-id/wwn-0x5000c500a1b2c3d4
bootloader
rootpw --lock
user --name=admin --groups=wheel --iscrypted --password=$6$exUserSalt$exampleUserCryptNotComputed
user --name=viewer --iscrypted --password=$6$exUserSalt$exampleUserCryptNotComputed
reboot

%packages
@^minimal-environment
%end

%addon com_redhat_kdump --disable
%end

%onerror
cat > /tmp/spv-install-failed.sh <<'SPV_EOF'
#!/bin/sh
# Installer error report (E4-1-c-5 subiquity error-commands, HF56 kickstart %onerror). Sends the tail of
# the given installer logs once so that the server can close the install step as failed without waiting for the timeout.
# $1 = report URL, $2 = guest token, $3 = installer stage name, $4... = log files to read. Never fails the caller.
URL=$1
TOKEN=$2
STAGE=$3
shift 3
LOG=""
for f in "$@"; do
  if [ -r "$f" ]; then
    LOG="$LOG $(tail -n 20 "$f" 2>/dev/null)"
  fi
done
# Keep the end: the newest lines of the last log are the ones nearest to the failure.
TAIL=$(printf '%s' "$LOG" | tr -cd '[:print:]\n' | tr -d '\\"' | tr '\n' ' ' | tail -c 3900)
BODY=$(printf '{"stage":"%s","logTail":"%s"}' "$STAGE" "$TAIL")
if command -v curl > /dev/null 2>&1; then
  curl -sS -m 20 -X POST -H "X-Guest-Token: $TOKEN" -H "Content-Type: application/json" --data "$BODY" "$URL"
elif command -v wget > /dev/null 2>&1; then
  wget -q -O- --header="X-Guest-Token: $TOKEN" --header="Content-Type: application/json" --post-data="$BODY" "$URL"
fi
exit 0
SPV_EOF
sh /tmp/spv-install-failed.sh http://pxe.example/api/pxe/v1/agent/rhel/install-failed 0123456789abcdef0123456789abcdef anaconda /tmp/anaconda.log /tmp/packaging.log /tmp/storage.log /tmp/program.log
%end

%post --log=/root/spv-post.log --erroronfail
mkdir -p /usr/local/sbin /etc/systemd/system
mkdir -p /etc/spv
chmod 0700 /etc/spv
umask 077
cat > /etc/spv/report.env <<'SPV_EOF'
SPV_REPORT_URL='http://pxe.example/api/pxe/v1/agent/rhel/complete'
SPV_GUEST_TOKEN='0123456789abcdef0123456789abcdef'
SPV_EXPECTED_UUID='4c4c4544-0042-3510-8051-b4c04f4e3332'
SPV_SERIAL='To_Be_Filled_By_O.E.M.'
SPV_DETAIL_URL='http://pxe.example/provisioning/server/00000000-0000-0000-0000-000000000042'
SPV_EOF
cat > /usr/local/sbin/spv-report <<'SPV_EOF'
#!/bin/sh
# ServerProvision first-boot install report (E4-1-b-5).
#   spv-report banner : run once by the kickstart %post. Writes the login banner naming the provisioning target.
#   spv-report        : run by spv-report.service on each boot until the report ends. Sends one completion report
#                       (with OS setting observations when the definition has that step),
#                       then removes every file the kickstart planted (unit, this script, /etc/spv, banner, post log)
#                       and masks the guest token in the kickstart copies under /root.
# Retries: SPV_REPORT_ATTEMPTS tries every SPV_REPORT_INTERVAL seconds per boot. After SPV_REPORT_MAX_BOOTS boots
# without an answer the report is given up and the files are removed the same way.
# SPV_ROOT prefixes every absolute path so that tests can run this script inside a scratch directory.
set -u
umask 077

R="${SPV_ROOT:-}"
ENV_FILE="$R/etc/spv/report.env"
BOOTS_FILE="$R/etc/spv/report.boots"
HEADER_FILE="$R/etc/spv/report.header"
ISSUE_FILE="$R/etc/issue.d/spv.issue"
UNIT_FILE="$R/etc/systemd/system/spv-report.service"
SELF="$R/usr/local/sbin/spv-report"
POST_LOG="$R/root/spv-post.log"
ATTEMPTS="${SPV_REPORT_ATTEMPTS:-40}"
INTERVAL="${SPV_REPORT_INTERVAL:-15}"
MAX_BOOTS="${SPV_REPORT_MAX_BOOTS:-5}"

say() {
  printf 'ServerProvision: %s\n' "$*"
}

lower() {
  printf '%s' "$1" | tr 'A-F' 'a-f'
}

machine_uuid() {
  if [ -r "$R/sys/class/dmi/id/product_uuid" ]; then
    lower "$(tr -d ' \n' < "$R/sys/class/dmi/id/product_uuid")"
  fi
}

# $1 = this machine's UUID. Prints match, MISMATCH or unknown.
identity() {
  if [ -z "$1" ]; then
    echo unknown
  elif [ "$1" = "$(lower "$SPV_EXPECTED_UUID")" ]; then
    echo match
  else
    echo MISMATCH
  fi
}

banner() {
  . "$ENV_FILE"
  m=$(machine_uuid)
  # Create the banner directory with the usual directory mode when it is missing (umask 077 would leave it 0700
  # and other packages' banner snippets unreadable). An existing directory keeps its mode. It is left in place afterwards.
  [ -d "$R/etc/issue.d" ] || mkdir -m 0755 -p "$R/etc/issue.d"
  {
    printf 'ServerProvision provisioning target\n'
    printf '  expected UUID : %s\n' "$SPV_EXPECTED_UUID"
    printf '  this machine  : %s (%s)\n' "${m:--}" "$(identity "$m")"
    printf '  serial        : %s\n' "$SPV_SERIAL"
    printf '  detail        : %s\n' "$SPV_DETAIL_URL"
    printf '\n'
  } > "$ISSUE_FILE"
  chmod 0644 "$ISSUE_FILE"
  cat "$ISSUE_FILE"
}

# $1 = key in /etc/os-release. Read with sed so that the file is never executed.
os_field() {
  sed -n "s/^$1=//p" "$R/etc/os-release" 2>/dev/null | head -n 1 | sed -e 's/^"//' -e 's/"$//'
}

# by-id name (wwn-0x...) of the whole disk holding /. Empty when / is not on a plain partition of a WWN disk.
root_disk() {
  src=$(findmnt -no SOURCE / 2>/dev/null) || return 0
  parent=$(lsblk -no PKNAME "$src" 2>/dev/null | head -n 1)
  [ -n "$parent" ] || return 0
  udevadm info --query=symlink --name="/dev/$parent" 2>/dev/null | tr ' ' '\n' \
    | sed -n 's|^disk/by-id/\(wwn-0x[0-9A-Fa-f]*\)$|\1|p' | head -n 1
}

# JSON string body: escape backslash and double quote, drop control characters.
json() {
  printf '%s' "$1" | tr -d '\000-\037' | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

# Prints the ',"osSetting":{...}' member, or nothing when the definition had no OS setting step (E4-1-b-7).
# SPV_SCRIPT_COUNT is always written for an OS setting step. SELinux is read only on RHEL, packages via dpkg-query on Debian family (/etc/debian_version), rpm otherwise (E4-1-c-6).
# Only observations are sent. The server compares them with the definition.
os_setting() {
  [ -n "${SPV_SCRIPT_COUNT:-}" ] || return 0
  se=""
  if [ "${SPV_CHECK_SELINUX:-}" = 1 ]; then se=$(getenforce 2>/dev/null | tr 'A-Z' 'a-z'); fi
  services=""
  for s in ${SPV_CHECK_SERVICES:-}; do
    st=$(systemctl is-enabled "$s" 2>/dev/null | head -n 1)
    services="$services${services:+,}{\"name\":\"$(json "$s")\",\"state\":\"$(json "${st:-unknown}")\"}"
  done
  packages=""
  for p in ${SPV_CHECK_PACKAGES:-}; do
    inst=false
    if [ -f "$R/etc/debian_version" ]; then
      if dpkg-query -W -f='${Status}' "$p" 2>/dev/null | grep -q 'install ok installed'; then inst=true; fi
    elif rpm -q --whatprovides --quiet "$p" > /dev/null 2>&1; then
      inst=true
    fi
    packages="$packages${packages:+,}{\"name\":\"$(json "$p")\",\"installed\":$inst}"
  done
  codes=""
  n=1
  while [ "$n" -le "${SPV_SCRIPT_COUNT:-0}" ]; do
    rc=""
    if [ -f "$R/etc/spv/scripts/$n.rc" ]; then
      rc=$(tr -cd '0-9' < "$R/etc/spv/scripts/$n.rc")
    fi
    codes="$codes${codes:+,}${rc:-null}"
    n=$((n + 1))
  done
  printf ',"osSetting":{"selinux":"%s","services":[%s],"packages":[%s],"scriptExitCodes":[%s]}' \
    "$(json "$se")" "$services" "$packages" "$codes"
}

# Prints the HTTP status, or 000 when the server could not be reached.
send() {
  curl -sS -o /dev/null -w '%{http_code}' --max-time 20 -X POST -H "@$HEADER_FILE" \
    -H 'Content-Type: application/json' --data "$1" "$SPV_REPORT_URL" 2>/dev/null || true
}

mask_file() {
  sed "s/$SPV_GUEST_TOKEN/REDACTED/g" "$1" > "$1.spv" && cat "$1.spv" > "$1"
  rm -f "$1.spv"
}

# RHEL keeps the kickstart copy with the token masked. Ubuntu keeps an autoinstall copy whose report.env line
# carries the token inside base64, so that copy is removed and the other installer logs are masked (E4-1-c-5).
mask_token() {
  for f in "$R/root/anaconda-ks.cfg" "$R/root/original-ks.cfg"; do
    [ -f "$f" ] && mask_file "$f"
  done
  if [ -d "$R/var/log/installer" ]; then
    rm -f "$R/var/log/installer/autoinstall-user-data"
    grep -rlIF "$SPV_GUEST_TOKEN" "$R/var/log/installer" 2>/dev/null | while read -r f; do mask_file "$f"; done
  fi
  return 0
}

# $1 = last journal line. Leaves nothing of ServerProvision on the installed system but the journal.
remove_all() {
  systemctl disable spv-report.service > /dev/null 2>&1 || true
  mask_token
  rm -f "$UNIT_FILE" "$ISSUE_FILE" "$POST_LOG"
  rm -rf "$R/etc/spv"
  systemctl daemon-reload > /dev/null 2>&1 || true
  say "$1"
  rm -f "$SELF"
}

report() {
  [ -f "$ENV_FILE" ] || exit 0
  . "$ENV_FILE"
  boots=$(cat "$BOOTS_FILE" 2>/dev/null | tr -cd '0-9')
  boots=$((${boots:-0} + 1))
  echo "$boots" > "$BOOTS_FILE"
  m=$(machine_uuid)
  say "provisioning target system UUID $SPV_EXPECTED_UUID, this machine ${m:--} ($(identity "$m")), serial $SPV_SERIAL"
  say "server detail $SPV_DETAIL_URL"
  body=$(printf '{"osId":"%s","osVersion":"%s","osPrettyName":"%s","kernel":"%s","hostname":"%s","rootDisk":"%s","systemUuid":"%s"%s}' \
    "$(json "$(os_field ID)")" "$(json "$(os_field VERSION_ID)")" "$(json "$(os_field PRETTY_NAME)")" \
    "$(json "$(uname -r)")" "$(json "$(uname -n)")" "$(json "$(root_disk)")" "$(json "$m")" "$(os_setting)")
  printf 'X-Guest-Token: %s\n' "$SPV_GUEST_TOKEN" > "$HEADER_FILE"
  n=0
  while [ "$n" -lt "$ATTEMPTS" ]; do
    n=$((n + 1))
    code=$(send "$body")
    case "$code" in
      200|400|401|404|409)
        remove_all "report finished with HTTP $code"
        exit 0
        ;;
    esac
    say "report attempt $n/$ATTEMPTS failed (HTTP $code)"
    if [ "$n" -lt "$ATTEMPTS" ]; then
      sleep "$INTERVAL"
    fi
  done
  if [ "$boots" -ge "$MAX_BOOTS" ]; then
    remove_all "report given up after $boots boots"
  else
    rm -f "$HEADER_FILE"
    say "report not delivered, retrying at next boot ($boots/$MAX_BOOTS)"
  fi
  exit 0
}

case "${1:-report}" in
  banner) banner ;;
  report) report ;;
  *) echo "usage: spv-report [banner]" >&2; exit 64 ;;
esac
SPV_EOF
cat > /etc/systemd/system/spv-report.service <<'SPV_EOF'
[Unit]
Description=ServerProvision first-boot install report
Wants=network-online.target
After=network-online.target
ConditionPathExists=/etc/spv/report.env

[Service]
Type=simple
ExecStart=/usr/local/sbin/spv-report
StandardOutput=journal+console
StandardError=journal+console

[Install]
WantedBy=multi-user.target
SPV_EOF
chmod 0600 /etc/spv/report.env
chmod 0700 /usr/local/sbin/spv-report
chmod 0644 /etc/systemd/system/spv-report.service
/usr/local/sbin/spv-report banner
if command -v restorecon > /dev/null 2>&1; then restorecon -F -R /etc/spv /usr/local/sbin/spv-report /etc/systemd/system/spv-report.service /etc/issue.d; fi
systemctl enable spv-report.service
%end
