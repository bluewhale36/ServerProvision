package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosStaleKind;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 템플릿이 담는 BIOS 설정 값 집합 — 기본값 대비 <b>변경분(diff)만</b>, coerce 후 타입 보존.
 *
 * <p>flat 1-depth 가 확정 설계다(U2-2 설계 report §03): 최종 적용 표면인 Redfish
 * {@code PATCH …/Bios/SD} 의 {@code Attributes} 와 구조 동형이라 execution 이 무변환 소비하고,
 * 화면의 중첩(페이지 계층)은 렌더 시 registry/SetupData 재조인으로 복원한다.</p>
 */
public record BiosSettingValues(Map<BiosAttributeName, BiosAttributeValue> entries) {

    public BiosSettingValues {
        if (entries == null || entries.isEmpty()) {
            // 도메인 invariant — 빈 템플릿은 존재 의미가 없다. 요청 검증(emptyDiff 400)의 최종 방어선.
            throw new IllegalArgumentException("BIOS 세팅 값은 최소 1개 속성을 가져야 합니다.");
        }
        entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    public int size() {
        return entries.size();
    }

    /** 템플릿이 바꾸는 속성의 이름들. */
    public Set<BiosAttributeName> names() {
        return entries.keySet();
    }

    /**
     * 이 값들이 주어진 속성 JSON 과 어긋나는 것들. 속성이 없거나, 읽기 전용이거나, 값이 허용 값이 아니면 어긋난다.
     * 상세의 경고 행, 호환 펌웨어 판정, 할당 차단, BIOS 설정 직전 대조가 모두 이 규칙 하나를 부른다.
     * 값 규칙은 {@code BiosAttributeType.validate} 에 맡겨 편집 화면의 저장 검증과 같은 판정을 쓴다.
     */
    public List<BiosStaleValue> staleAgainst(Map<BiosAttributeName, BiosAttribute> registry) {
        List<BiosStaleValue> stale = new ArrayList<>();
        for (Map.Entry<BiosAttributeName, BiosAttributeValue> entry : entries.entrySet()) {
            String raw = String.valueOf(entry.getValue().jsonValue());
            staleKindOf(registry.get(entry.getKey()), raw).ifPresent(found ->
                    stale.add(new BiosStaleValue(entry.getKey(), raw, found.kind(), found.allowed())));
        }
        return List.copyOf(stale);
    }

    private static Optional<Found> staleKindOf(BiosAttribute attr, String raw) {
        if (attr == null) {
            return Optional.of(new Found(BiosStaleKind.MISSING_ATTRIBUTE, List.of()));
        }
        if (attr.readOnly()) {
            return Optional.of(new Found(BiosStaleKind.READ_ONLY, List.of()));
        }
        try {
            attr.type().validate(attr, raw);
            return Optional.empty();
        } catch (InvalidBiosValueException notAllowed) {
            return Optional.of(new Found(BiosStaleKind.VALUE_NOT_ALLOWED, attr.type().allowedValues(attr)));
        }
    }

    /** 어긋난 방식과 그때 보일 허용 값. */
    private record Found(BiosStaleKind kind, List<String> allowed) {
    }
}
