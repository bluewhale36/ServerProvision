package com.example.serverprovision.management.bios.dto.request;

import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 승인 창의 템플릿 표를 좁히는 조회 조건. 창을 열 때는 조건이 없고, 창 안에서 다시 검색할 때 실린다.
 *
 * @param q         템플릿 이름의 일부. 비면 전체
 * @param relations 보일 상태. 비면 전체
 */
public record BiosApprovalTemplatePickerRequest(String q, Set<BiosApprovalTemplateRelation> relations) {

    public BiosApprovalTemplatePickerRequest {
        q = (q == null || q.isBlank()) ? null : q.trim();
        EnumSet<BiosApprovalTemplateRelation> chosen = EnumSet.noneOf(BiosApprovalTemplateRelation.class);
        if (relations != null) {
            relations.stream().filter(relation -> relation != null).forEach(chosen::add);
        }
        relations = Set.copyOf(chosen);
    }

    /** 조건 없음. */
    public static BiosApprovalTemplatePickerRequest none() {
        return new BiosApprovalTemplatePickerRequest(null, null);
    }

    /** 조회 조건 창의 상태 칩. 표에 보이는 순서와 같다. */
    public List<BiosApprovalTemplateRelation> relationOptions() {
        return List.of(BiosApprovalTemplateRelation.values());
    }
}
