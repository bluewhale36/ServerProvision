"""E4-1-c-3 CP5 표본 검사. 인자: 표본 디렉터리.
YAML 은 ruby(Psych)로 JSON 으로 바꿔 읽는다. early-commands 는 리눅스 컨테이너(mariadb:11.4, GNU sed · readlink)에서 가짜 블록 장치로 돌린다."""
import json
import os
import shutil
import subprocess
import sys

sample_dir = sys.argv[1]
IMAGE = "mariadb:11.4"


def load_yaml(path):
    out = subprocess.run(["ruby", "-ryaml", "-rjson", "-e", "puts JSON.dump(YAML.load_file(ARGV[0]))", path],
                         capture_output=True, text=True, check=True).stdout
    return json.loads(out)

PLACEHOLDER = "__SPV_OS_DISK__"
fail = 0


def check(label, ok, detail=""):
    global fail
    print(("[통과] " if ok else "[실패] ") + label + (" : " + detail if detail else ""))
    if not ok:
        fail += 1


for name in sorted(os.listdir(sample_dir)):
    if not name.endswith(".user-data"):
        continue
    text = open(os.path.join(sample_dir, name), encoding="utf-8").read()
    check(name + " #cloud-config 머리", text.startswith("#cloud-config\nautoinstall:\n"))
    check(name + " 평문 비밀번호 없음", "Plain" not in text)
    ai = load_yaml(os.path.join(sample_dir, name))["autoinstall"]
    check(name + " 고정 키", ai["version"] == 1 and ai["refresh-installer"] == {"update": False}
          and ai["apt"]["geoip"] is False and ai["updates"] == "security" and ai["shutdown"] == "reboot")
    ids = {}
    refs_ok = True
    for action in ai["storage"]["config"]:
        ids[action["id"]] = action["type"]
        ref = action.get("device") if action["type"] in ("partition", "mount") else action.get("volume")
        expected = {"partition": "disk", "format": "partition", "mount": "format"}.get(action["type"])
        if expected and ids.get(ref) != expected:
            refs_ok = False
    check(name + " storage 참조 끊김 0", refs_ok, str(len(ai["storage"]["config"])) + " 동작")
    print("    late-commands: " + repr(ai.get("late-commands")))

# A5 · B1: early-commands 를 리눅스 컨테이너에서 가짜 by-id 와 가짜 /autoinstall.yaml 로 실행
basic = open(os.path.join(sample_dir, "p1-basic.user-data"), encoding="utf-8").read()
line = [l for l in basic.splitlines() if "readlink -f" in l][0].strip()[2:]
cmd = line.replace("/dev/disk/by-id/", "/tmp/by-id/").replace("/autoinstall.yaml", "/tmp/autoinstall.yaml")
print("    실행한 명령: " + cmd)
if shutil.which("docker") is None:
    print("[건너뜀] docker 없음: A5 · B1 을 하지 않는다")
else:
    for case, link in (("A5 장치 있음", True), ("B1 장치 없음", False)):
        setup = "mkdir -p /tmp/by-id && printf 'path: __SPV_OS_DISK__\\n' > /tmp/autoinstall.yaml && mknod /tmp/fakeblk b 7 200"
        if link:
            setup += " && ln -s /tmp/fakeblk /tmp/by-id/wwn-0x5000c500a1b2c3d4"
        script = setup + "; " + cmd + "; echo rc=$?; cat /tmp/autoinstall.yaml"
        out = subprocess.run(["docker", "run", "--rm", "--entrypoint", "sh", IMAGE, "-c", script],
                             capture_output=True, text=True).stdout
        rc = int(out.split("rc=")[1].split()[0])
        after = out.split("rc=")[1].split("\n", 1)[1].strip()
        if link:
            check(case, rc == 0 and after == "path: /tmp/fakeblk", "rc=%d, 결과=%s" % (rc, after))
        else:
            check(case, rc != 0 and PLACEHOLDER in after, "rc=%d, 결과=%s" % (rc, after))

print("실패 %d" % fail)
sys.exit(1 if fail else 0)
