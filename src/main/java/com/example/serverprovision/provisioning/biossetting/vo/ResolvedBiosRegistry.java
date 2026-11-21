package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistrySource;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;

import java.util.Map;

/**
 * "이 보드의 레지스트리" 로 해석된 결과(E3-3 R2, S23-2-1) — 메뉴 트리(레지스트리 + SetupData 결합본)와 어느 버전의 자료를
 * 왜 썼는지를 한 벌로 든다. 배지 문구는 이 사실들로 만든다(화면마다 조립하지 않는다).
 *
 * @param registryOriginBadge 레지스트리 행의 출처 부분(예: "2026-11-21 채집, 10.0.0.15")
 */
public record ResolvedBiosRegistry(
        BiosSetupMenu menu,
        BiosRegistrySource source,
        BiosVersionTarget target,
        BiosVersion registryVersion,
        String registryOriginBadge,
        BiosVersion setupDataVersion
) {

    public Map<BiosAttributeName, BiosAttribute> registry() {
        return menu.registry();
    }

    /**
     * 배지 문구(앞의 "레지스트리 " 는 화면이 붙인다). 목표 그대로면 "F44, 2026-11-21 채집, 10.0.0.15",
     * 대신했으면 "F29(목표 F44 자료 없음)". 메뉴 자료가 다른 버전이면 ", 메뉴 자료 F29" 를 덧붙인다.
     */
    public String label() {
        String note = basisNote();
        String head = note == null
                ? registryVersion + ", " + registryOriginBadge
                : registryVersion + "(" + note + ")";
        return setupDataVersion.equals(registryVersion) ? head : head + ", 메뉴 자료 " + setupDataVersion;
    }

    /**
     * 할당 사유에 넣는 레지스트리 표기. 목표 그대로면 배지와 같고, 대신했으면 "목표 F31 자료 없음, F30 기준" 꼴로
     * 무엇을 기준으로 대조했는지 밝힌다.
     */
    public String reasonLabel() {
        String note = basisNote();
        if (note == null) {
            return label();
        }
        return source.isTarget() ? note : note + ", " + registryVersion + " 기준";
    }

    /** 목표와 실제로 쓴 버전의 관계(예: "목표 F31 자료 없음"). 설명할 것이 없으면 {@code null}. */
    public String basisNote() {
        return target.basis().note(target.version(), registryVersion, source.isTarget());
    }
}
