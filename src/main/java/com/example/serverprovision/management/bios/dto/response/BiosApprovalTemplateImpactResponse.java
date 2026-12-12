package com.example.serverprovision.management.bios.dto.response;

import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 승인하려는 BIOS 펌웨어가 그 메인보드의 BIOS 세팅 템플릿마다 맞는지. 승인 창의 템플릿 줄이다.
 *
 * @param materialsReadable 이 펌웨어의 자료를 읽어 템플릿과 대 볼 수 있었는가
 * @param rows              창에 보이는 순서의 줄
 */
public record BiosApprovalTemplateImpactResponse(boolean materialsReadable, List<Row> rows) {

    public static BiosApprovalTemplateImpactResponse none() {
        return new BiosApprovalTemplateImpactResponse(true, List.of());
    }

    /**
     * 템플릿 한 줄.
     *
     * @param mismatchCount               이 펌웨어와 맞지 않는 값의 수. 대 보지 못했으면 0 이다
     * @param definitionCount             이 템플릿을 쓰는 세팅 정의서 수(휴지통 제외)
     * @param mismatchedCompatibleVersions 이미 든 다른 호환 펌웨어 가운데 템플릿의 값과 맞지 않는 것의 버전
     * @param copyUrl                     이 템플릿의 복제 화면
     */
    public record Row(Long templateId, String name, BiosApprovalTemplateRelation relation, int mismatchCount,
                      long definitionCount, List<String> mismatchedCompatibleVersions, String copyUrl,
                      long overlapDefinitionCount) {

        public Row(Long templateId, String name, BiosApprovalTemplateRelation relation, int mismatchCount,
                   long definitionCount, List<String> mismatchedCompatibleVersions, String copyUrl) {
            this(templateId, name, relation, mismatchCount, definitionCount, mismatchedCompatibleVersions, copyUrl, 0);
        }

        /**
         * 창을 열 때 미리 고르는가. 이 템플릿에 펌웨어를 더하면 같은 정의서의 다른 템플릿과 선언이 겹치는 정의서가 있으면
         * 미리 고르지 않는다(U10 Q7). 고를 수는 있고, 고를지는 운영자가 정한다.
         */
        public boolean preselected() {
            return addable() && overlapDefinitionCount == 0;
        }

        public Row withOverlap(long count) {
            return new Row(templateId, name, relation, mismatchCount, definitionCount, mismatchedCompatibleVersions, copyUrl, count);
        }

        public boolean addable() {
            return relation.addable();
        }

        public boolean mismatched() {
            return relation == BiosApprovalTemplateRelation.MISMATCHED;
        }

        /** 이미 선언이 있는데 값이 이 펌웨어와 맞지 않는가. 다시 승인하는 펌웨어에서 생긴다. */
        public boolean declaredButMismatched() {
            return relation.declared() && mismatchCount > 0;
        }
    }

    /** 호환으로 더할 수 있는 템플릿이 하나라도 있는가. 없으면 창은 더한다는 말을 하지 않는다. */
    public boolean hasAddable() {
        return rows.stream().anyMatch(Row::addable);
    }

    public boolean hasMismatched() {
        return rows.stream().anyMatch(Row::mismatched);
    }

    /**
     * 승인 창의 조회 조건에 맞는 줄. 순서는 그대로다.
     *
     * @param nameQuery 템플릿 이름의 일부. {@code null} 이면 이름으로 거르지 않는다
     * @param relations 보일 관계. 비어 있으면 관계로 거르지 않는다
     */
    public List<Row> rowsMatching(String nameQuery, Set<BiosApprovalTemplateRelation> relations) {
        String needle = nameQuery == null ? "" : nameQuery.toLowerCase(Locale.ROOT);
        return rows.stream()
                .filter(row -> relations.isEmpty() || relations.contains(row.relation()))
                .filter(row -> row.name().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }
}
