package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.Map;

/**
 * "이 보드의 BIOS 자료" 로 고른 결과. 메뉴 트리(속성 JSON 과 메뉴 XML 을 합친 것)와 어느 펌웨어의 자료인지를 한 벌로 든다.
 * 배지 문구는 이 사실들로 만든다(화면마다 조립하지 않는다).
 *
 * @param registryOriginBadge 속성 JSON 행의 출처 부분(예: "2026-11-30 업로드")
 * @param substituted         판정할 펌웨어를 알 수 없어 굽기 목표 펌웨어로 대신했는가
 */
public record ResolvedBiosRegistry(
        BiosSetupMenu menu,
        BiosVersion firmwareVersion,
        String registryOriginBadge,
        boolean substituted
) {

    /** 그 펌웨어의 자료 그대로 고른 결과. */
    public static ResolvedBiosRegistry of(BiosSetupMenu menu, BiosVersion firmwareVersion, String registryOriginBadge) {
        return new ResolvedBiosRegistry(menu, firmwareVersion, registryOriginBadge, false);
    }

    /** 판정할 펌웨어를 몰라 이 펌웨어로 대신했다는 표시를 단 결과. */
    public ResolvedBiosRegistry asSubstitute() {
        return new ResolvedBiosRegistry(menu, firmwareVersion, registryOriginBadge, true);
    }

    public Map<BiosAttributeName, BiosAttribute> registry() {
        return menu.registry();
    }

    /** 배지 문구(앞의 "BIOS " 는 화면이 붙인다). 예: "F31, 2026-11-30 업로드". */
    public String label() {
        return firmwareVersion + ", " + registryOriginBadge;
    }

    /** 할당 사유에 넣는 표기. 대신했으면 무엇을 기준으로 대조했는지 밝힌다. */
    public String reasonLabel() {
        return substituted ? "판정할 펌웨어를 알 수 없어 최신 승인 펌웨어 " + firmwareVersion + " 기준" : label();
    }
}
