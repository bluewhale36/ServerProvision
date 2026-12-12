package com.example.serverprovision.execution.engine.raid;

import com.example.serverprovision.management.raidcard.enums.RaidChipFamily;
import com.example.serverprovision.management.raidcard.enums.RaidLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E3.5-3 V10 — 집행 payload 의 계획 파생과 직렬화 왕복(agent.sh 계약), 칩 판별 힌트의 형식.
 */
class RaidApplyPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private RaidPlan plan() {
        return new RaidPlan(true,
                List.of(new PlannedVolume("spvR1V1", RaidLevel.RAID1, List.of("252:0", "252:1"),
                        1L, PlannedVolumeRole.OS, 1, "wb pdcache=off", List.of("autobgi=off"), "full", null, null)),
                List.of(new PlannedPassthrough("252:4", 1L, PlannedVolumeRole.DATA, 2)),
                List.of(), List.of(), null);
    }

    @Test
    @DisplayName("from — 계획에서 집행에 필요한 것만 추린다(볼륨 명세 · jbod · 선행 삭제)")
    void from_extractsExecutionEssentials() {
        RaidApplyPayload payload = RaidApplyPayload.from(plan());
        assertThat(payload.deleteExisting()).isTrue();
        assertThat(payload.volumes()).singleElement().satisfies(v -> {
            assertThat(v.name()).isEqualTo("spvR1V1");
            assertThat(v.level()).isEqualTo(RaidLevel.RAID1);
            assertThat(v.slots()).containsExactly("252:0", "252:1");
            // E3.5-6 — 조립 3필드는 계획에서 그대로 복사된다(조립 주체 = 서버 VdParameters)
            assertThat(v.createOpts()).isEqualTo("wb pdcache=off");
            assertThat(v.setOps()).containsExactly("autobgi=off");
            assertThat(v.init()).isEqualTo("full");
        });
        assertThat(payload.jbod()).containsExactly("252:4");
    }

    @Test
    @DisplayName("직렬화 왕복 — JSON 으로 나갔다 돌아와도 같다(agent.sh 파싱 계약의 형태 고정)")
    void jsonRoundTrip() {
        RaidApplyPayload payload = RaidApplyPayload.from(plan());
        String json = objectMapper.writeValueAsString(payload);
        assertThat(json).contains("\"name\":\"spvR1V1\"").contains("\"level\":\"RAID1\"")
                .contains("\"deleteExisting\":true")
                // agent.sh 파이프 파싱이 이 키 순서(slots → createOpts → setOps → init)에 묶인다(E3.5-6)
                .contains("\"createOpts\":\"wb pdcache=off\",\"setOps\":[\"autobgi=off\"],\"init\":\"full\"");
        assertThat(objectMapper.readValue(json, RaidApplyPayload.class)).isEqualTo(payload);
    }

    @Test
    @DisplayName("동결 계획(RaidPlan)도 직렬화 왕복 — PLANNED statusMeta 의 형태 고정")
    void frozenPlanRoundTrip() {
        String json = objectMapper.writeValueAsString(plan());
        assertThat(objectMapper.readValue(json, RaidPlan.class)).isEqualTo(plan());
    }

    @Test
    @DisplayName("R17 드라이버 힌트 — driver=계열 공백 구분 · 선언 순, 파서 판별과 같은 SSOT · 계열 밖 드라이버는 empty")
    void agentDriverHint_format() {
        assertThat(RaidChipFamily.agentDriverHint()).isEqualTo("mpt3sas=MPT_IR megaraid_sas=MEGARAID");
        assertThat(RaidChipFamily.fromKernelDriver("megaraid_sas")).contains(RaidChipFamily.MEGARAID);
        assertThat(RaidChipFamily.fromKernelDriver("mpt3sas")).contains(RaidChipFamily.MPT_IR);
        // 9600 계열 HBA(mpi3mr) · 바인딩 없음은 계열이 아니다 — 칩 ID 목록 없이 판별한다(HF22 의 CRA4760 은 커널이 megaraid_sas 를 붙인다)
        assertThat(RaidChipFamily.fromKernelDriver("mpi3mr")).isEmpty();
        assertThat(RaidChipFamily.fromKernelDriver(null)).isEmpty();
    }
}
