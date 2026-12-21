package com.example.serverprovision.execution.engine.osinstall;

import java.util.Objects;

/**
 * 설치할 OS 계정 하나의 재료(kickstart {@code user}, autoinstall identity · late-commands). crypt 는 SHA-512 crypt 값이며
 * toString 에 싣지 않는다. 비밀번호 없는 사용자는 설치 해석이 막으므로 crypt 는 늘 있다(HF54).
 */
public record InstallUser(String name, String crypt, boolean sudoer) {

    public InstallUser {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(crypt, "crypt");
    }

    @Override
    public String toString() {
        return "InstallUser[name=" + name + ", crypt=****, sudoer=" + sudoer + "]";
    }
}
