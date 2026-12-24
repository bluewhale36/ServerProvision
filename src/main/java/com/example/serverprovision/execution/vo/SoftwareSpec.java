package com.example.serverprovision.execution.vo;

/**
 * 펌웨어·소프트웨어 인벤토리 수집 계약(E1-2) — {@code guest_server_detail.software_spec} JSON 의 앱측 구조.
 * bmcVersion 은 이번 수집 범위 밖(에이전트 미보고 시 null) — E2 의 BMC 대조 skip 판정(DEC-34) 입력으로
 * 확장될 자리다.
 */
public record SoftwareSpec(String biosVersion, String bmcVersion) {

    /** 저장 값이 없거나 읽을 수 없을 때의 시작점. */
    public static final SoftwareSpec EMPTY = new SoftwareSpec(null, null);

    public SoftwareSpec withBiosVersion(String version) {
        return new SoftwareSpec(version, bmcVersion);
    }

    public SoftwareSpec withBmcVersion(String version) {
        return new SoftwareSpec(biosVersion, version);
    }
}
