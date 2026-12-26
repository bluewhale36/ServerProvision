package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.vo.TemplateReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** HF74, HF75 — 템플릿 삭제를 막는 사유와 그 순서. */
class BiosSettingTemplateDeletePolicyTest {

    private static final String USED = "정의서에서 사용 중인 템플릿은 삭제할 수 없습니다. 정의서: ";
    private static final TemplateReference LIVE = new TemplateReference("표준 설정", false);
    private static final TemplateReference TRASHED = new TemplateReference("old-v2", true);

    private static BiosSettingTemplateDeletePolicy policy(boolean usedByRunning, TemplateReference... definitions) {
        return new BiosSettingTemplateDeletePolicy(id -> List.of(definitions), id -> usedByRunning);
    }

    @Test
    @DisplayName("정의서에서 뺀 뒤에도 진행 중인 서버가 쓰면 막는다")
    void runningServerBlocks() {
        assertThat(policy(true).blockReason(1L))
                .contains("이 템플릿을 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
    }

    @Test
    @DisplayName("둘 다면 진행이 끝나도 남는 정의서 쪽을 말한다")
    void definitionFirst() {
        assertThat(policy(true, LIVE).blockReason(1L)).contains(USED + "표준 설정");
    }

    @Test
    @DisplayName("휴지통의 정의서만 쓰면 이름과 함께 휴지통에 있다고 말한다")
    void trashedDefinition() {
        assertThat(policy(false, TRASHED).blockReason(1L)).contains(USED + "old-v2(휴지통)");
    }

    @Test
    @DisplayName("둘까지는 모두 적고, 셋부터는 앞의 둘과 나머지 수를 적는다")
    void manyDefinitions() {
        assertThat(policy(false, LIVE, TRASHED).blockReason(1L)).contains(USED + "표준 설정, old-v2(휴지통)");
        TemplateReference[] five = IntStream.rangeClosed(1, 5).mapToObj(i -> new TemplateReference("정의서" + i, false))
                .toArray(TemplateReference[]::new);
        assertThat(policy(false, five).blockReason(1L)).contains(USED + "정의서1, 정의서2 외 3개");
    }

    @Test
    @DisplayName("쓰는 곳이 없으면 막지 않는다")
    void free() {
        assertThat(policy(false).blockReason(1L)).isEmpty();
    }
}
