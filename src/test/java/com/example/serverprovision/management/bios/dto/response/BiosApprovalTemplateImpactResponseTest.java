package com.example.serverprovision.management.bios.dto.response;

import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse.Row;
import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 승인 창의 템플릿 줄. 조회 조건으로 줄을 추리는 규칙과, 조건과 상관없이 전부를 보고 정하는 사실을 본다. */
class BiosApprovalTemplateImpactResponseTest {

    private static Row row(long id, String name, BiosApprovalTemplateRelation relation) {
        return new Row(id, name, relation, 0, 0, List.of(), "/provisioning/bios-setting/" + id + "/copy");
    }

    private final BiosApprovalTemplateImpactResponse impact = new BiosApprovalTemplateImpactResponse(true, List.of(
            row(1L, "Rocky 표준", BiosApprovalTemplateRelation.ADDABLE),
            row(2L, "rocky 성능", BiosApprovalTemplateRelation.MISMATCHED),
            row(3L, "Windows 표준", BiosApprovalTemplateRelation.COMPATIBLE),
            row(4L, "기본", BiosApprovalTemplateRelation.BASE)));

    @Test
    @DisplayName("조건이 없으면 전부를 순서대로 돌려준다")
    void noCondition() {
        assertThat(impact.rowsMatching(null, Set.of())).extracting(Row::templateId).containsExactly(1L, 2L, 3L, 4L);
    }

    @Test
    @DisplayName("이름은 일부만 맞아도 되고 대소문자를 가리지 않는다")
    void byName() {
        assertThat(impact.rowsMatching("ROCKY", Set.of())).extracting(Row::templateId).containsExactly(1L, 2L);
        assertThat(impact.rowsMatching("표준", Set.of())).extracting(Row::templateId).containsExactly(1L, 3L);
        assertThat(impact.rowsMatching("없는 이름", Set.of())).isEmpty();
    }

    @Test
    @DisplayName("상태는 고른 것 가운데 하나면 맞고, 이름과 함께 걸면 둘 다 맞아야 한다")
    void byRelation() {
        Set<BiosApprovalTemplateRelation> declared = Set.of(BiosApprovalTemplateRelation.COMPATIBLE, BiosApprovalTemplateRelation.BASE);

        assertThat(impact.rowsMatching(null, declared)).extracting(Row::templateId).containsExactly(3L, 4L);
        assertThat(impact.rowsMatching("표준", declared)).extracting(Row::templateId).containsExactly(3L);
    }

    @Test
    @DisplayName("줄을 추려도 창의 문장을 정하는 사실은 전부를 본다")
    void factsIgnoreCondition() {
        assertThat(impact.rowsMatching("기본", Set.of())).hasSize(1);
        assertThat(impact.hasAddable()).isTrue();
        assertThat(impact.hasMismatched()).isTrue();
    }

    @Test
    @DisplayName("배지의 말과 색은 관계가 갖는다. 이미 선언이 있는 관계는 호환과 기준 둘이다")
    void relationBadge() {
        assertThat(BiosApprovalTemplateRelation.MISMATCHED.label()).isEqualTo("불일치");
        assertThat(BiosApprovalTemplateRelation.MISMATCHED.cssClass()).isEqualTo("n-badge-orange");
        assertThat(BiosApprovalTemplateRelation.values()).filteredOn(BiosApprovalTemplateRelation::declared)
                .containsExactly(BiosApprovalTemplateRelation.COMPATIBLE, BiosApprovalTemplateRelation.BASE);
        assertThat(BiosApprovalTemplateRelation.values()).filteredOn(BiosApprovalTemplateRelation::addable)
                .containsExactly(BiosApprovalTemplateRelation.ADDABLE);
    }
}
