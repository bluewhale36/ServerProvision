package com.example.serverprovision.provisioning.biossetting.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** HF74 — 템플릿 삭제를 막는 사유의 순서. */
class BiosSettingTemplateDeletePolicyTest {

    private static BiosSettingTemplateDeletePolicy policy(boolean usedByDefinition, boolean usedByRunning) {
        return new BiosSettingTemplateDeletePolicy(id -> usedByDefinition, id -> usedByRunning);
    }

    @Test
    @DisplayName("정의서에서 뺀 뒤에도 진행 중인 서버가 쓰면 막는다")
    void runningServerBlocks() {
        assertThat(policy(false, true).blockReason(1L))
                .contains("이 템플릿을 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
    }

    @Test
    @DisplayName("둘 다면 진행이 끝나도 남는 정의서 쪽을 말한다")
    void definitionFirst() {
        assertThat(policy(true, true).blockReason(1L)).contains(BiosSettingTemplateDeletePolicy.USED_BY_DEFINITION);
    }

    @Test
    @DisplayName("쓰는 곳이 없으면 막지 않는다")
    void free() {
        assertThat(policy(false, false).blockReason(1L)).isEmpty();
    }
}
