package com.example.serverprovision.management.bios.dto.request;

import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;

/** 승인 창의 템플릿 표를 좁히는 조건. 빈 값을 조건 없음으로 고르게 하고 상태 칩의 순서를 준다. */
class BiosApprovalTemplatePickerRequestTest {

    @Test
    @DisplayName("이름은 앞뒤 공백을 떼고, 공백뿐이면 조건 없음이다. 상태가 없으면 빈 집합이다")
    void normalizes() {
        assertThat(new BiosApprovalTemplatePickerRequest("  표준 ", null).q()).isEqualTo("표준");
        assertThat(new BiosApprovalTemplatePickerRequest("   ", null)).isEqualTo(BiosApprovalTemplatePickerRequest.none());
        assertThat(BiosApprovalTemplatePickerRequest.none().relations()).isEmpty();
    }

    @Test
    @DisplayName("빈 칩 값(null 원소)은 버린다. 주소에 상태를 비운 채 넣어도 조건이 생기지 않는다")
    void dropsNullRelations() {
        BiosApprovalTemplatePickerRequest request = new BiosApprovalTemplatePickerRequest(null,
                new HashSet<>(Arrays.asList(BiosApprovalTemplateRelation.BASE, null)));

        assertThat(request.relations()).containsExactly(BiosApprovalTemplateRelation.BASE);
    }

    @Test
    @DisplayName("상태 칩은 표에 보이는 순서(추가 가능, 불일치, 대조 불가, 호환, 기준)다")
    void relationOptions() {
        assertThat(BiosApprovalTemplatePickerRequest.none().relationOptions())
                .extracting(BiosApprovalTemplateRelation::label)
                .containsExactly("추가 가능", "불일치", "대조 불가", "호환", "기준");
    }
}
