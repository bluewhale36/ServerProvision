package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.osinstall.InstallPartition;
import com.example.serverprovision.execution.engine.osinstall.InstallUser;
import com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingPlan;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 정의서에서 온 autoinstall 재료(해석이 끝난 값, E4-1-c-3). 비밀번호는 crypt, 파티션 형식은 curtin 이름이다. 첫 사용자가
 * identity 가 된다. 실행 때만 아는 값(대상 디스크 · 미러 · instance-id)은 {@code AutoinstallRuntime} 이 따로 나른다.
 *
 * @param sshPasswordLogin 비밀번호 SSH 로그인이 실제로 열리는가(정의서의 {@code sshPasswordLoginOpen()})
 * @param osSetting        정의서에 OS 설정 단계가 있을 때만 있다(E4-1-c-6)
 */
public record UbuntuInstallTarget(
        String hostname,
        String timezone,
        boolean utc,
        List<InstallPartition> partitions,
        List<InstallUser> users,
        boolean installSshServer,
        boolean sshPasswordLogin,
        Optional<OsSettingPlan> osSetting
) {

    /** OS 설정 단계가 없는 정의서의 목표. */
    public UbuntuInstallTarget(String hostname, String timezone, boolean utc, List<InstallPartition> partitions,
                               List<InstallUser> users, boolean installSshServer, boolean sshPasswordLogin) {
        this(hostname, timezone, utc, partitions, users, installSshServer, sshPasswordLogin, Optional.empty());
    }

    public UbuntuInstallTarget {
        Objects.requireNonNull(hostname, "hostname");
        Objects.requireNonNull(timezone, "timezone");
        Objects.requireNonNull(osSetting, "osSetting");
        partitions = List.copyOf(partitions);
        users = List.copyOf(users);
        if (users.isEmpty()) {
            throw new IllegalArgumentException("Ubuntu 설치에는 사용자가 한 명 이상 있어야 한다(identity)");
        }
        // 설치 프로그램은 identity 를 늘 관리자로 만든다. sudo 아닌 첫 사용자는 해석이 막으므로 여기 오면 프로그램 결함이다(HF54).
        if (!users.get(0).sudoer()) {
            throw new IllegalArgumentException("Ubuntu 설치의 첫 사용자(identity)는 sudo 여야 한다");
        }
    }

    /** autoinstall identity 가 되는 사용자. */
    public InstallUser identity() {
        return users.get(0);
    }

    /** identity 뒤에 late-commands 로 만드는 사용자들. */
    public List<InstallUser> additionalUsers() {
        return users.subList(1, users.size());
    }
}
