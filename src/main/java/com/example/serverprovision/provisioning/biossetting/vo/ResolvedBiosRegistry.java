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
 */
public record ResolvedBiosRegistry(
        BiosSetupMenu menu,
        BiosVersion firmwareVersion,
        String registryOriginBadge
) {

    public static ResolvedBiosRegistry of(BiosSetupMenu menu, BiosVersion firmwareVersion, String registryOriginBadge) {
        return new ResolvedBiosRegistry(menu, firmwareVersion, registryOriginBadge);
    }

    public Map<BiosAttributeName, BiosAttribute> registry() {
        return menu.registry();
    }

    /** 배지 문구(앞의 "BIOS " 는 화면이 붙인다). 예: "F31, 2026-11-30 업로드". */
    public String label() {
        return firmwareVersion + ", " + registryOriginBadge;
    }
}
