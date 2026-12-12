package com.example.serverprovision.execution.engine.osinstall;

import java.util.Objects;

/**
 * 설치할 파티션 하나의 재료. fsType 은 계열 설치 프로그램의 형식 이름을 공급자가 채운 값이다(kickstart efi · xfs, curtin fat32 · ext4,
 * E4-1-c-3). sizeMiB 는 MiB 로 환산된 값이다(grow 이고 크기 0 이면 1, kickstart {@code --size=1 --grow}).
 */
public record InstallPartition(String mountPoint, String fsType, long sizeMiB, boolean grow) {

    public InstallPartition {
        Objects.requireNonNull(mountPoint, "mountPoint");
        Objects.requireNonNull(fsType, "fsType");
        if (sizeMiB < 1) {
            throw new IllegalArgumentException("sizeMiB 는 1 이상이어야 한다: " + mountPoint);
        }
    }
}
