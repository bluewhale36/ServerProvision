package com.example.serverprovision.provisioning.setting.dto.response;

import java.util.List;

/**
 * 세팅 정의서 폼의 메인보드 후보 하나와 그 보드의 BIOS, BMC 펌웨어 선택지.
 *
 * <p>휴지통에 없는 메인보드는 비활성이어도 후보에 든다. 비활성 메인보드는 {@code blockReason} 이 있어 폼이 체크박스를 막는다
 * (2026-12-12 사용자 지시. 빼 버리면 등록한 메인보드가 왜 없는지 화면에서 알 수 없다).
 * {@code enabled} 는 상태 표지가 쓰는 사실이고 {@code blockReason} 은 고를 수 있는지의 판정이라 따로 둔다.</p>
 * <p>사용 중단 권고와 미검증({@code supported} 가 거짓)은 고를 수 있다. 사용 중단은 확인 창이, 미검증은 개시가 다룬다.</p>
 */
public record SettingBoardOptionResponse(
        Long boardModelId,
        String name,
        boolean enabled,
        String blockReason,
        boolean deprecated,
        String deprecatedAtDisplay,
        String description,
        boolean supported,
        String supportLabel,
        List<FirmwareOption> biosList,
        List<FirmwareOption> bmcList
) {

    /** 정의서가 이 메인보드를 고를 수 있는가. 고를 수 없는 메인보드의 펌웨어는 폼이 선택지로 그리지 않는다. */
    public boolean selectable() {
        return blockReason == null;
    }

    /**
     * 이 메인보드의 굽기 목표인 BIOS 펌웨어의 id. {@code biosList} 가 승인되고 활성인 펌웨어만 순위 순으로 들기 때문에 첫 항목이다.
     * 폼은 '최신 버전' 을 고른 정의서가 구울 BIOS 펌웨어를 이 값으로 안다. 쓸 펌웨어가 없으면 null 이다.
     */
    public Long biosFlashTargetId() {
        return biosList.isEmpty() ? null : biosList.getFirst().id();
    }

    /** BIOS/BMC 펌웨어 선택 항목 (id + 표시 버전 + deprecated 메타·설명 — 선택 시 확인 modal 용). */
    public record FirmwareOption(Long id, String version, boolean deprecated, String deprecatedAtDisplay, String description) {
    }
}
