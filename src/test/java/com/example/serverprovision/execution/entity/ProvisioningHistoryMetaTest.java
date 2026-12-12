package com.example.serverprovision.execution.entity;

import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2-4 R5 · R7 — 원장 meta 의 화면 판독. note 는 detail 우선 · origin 폴백이고, 자원 이름(name)은
 * 표시용으로만 실려 대조 재료(target)와 분리되며 닫힘을 지나도 살아남는다.
 */
class ProvisioningHistoryMetaTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 8, 31, 12, 0);

    private static GuestServer server() {
        return GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
    }

    @Test
    @DisplayName("displayNote — detail 이 있으면 그것, 없으면 origin 코드, 시작 · 운영자 마커는 null")
    void displayNotePrecedence() {
        ProvisioningHistory withDetail = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta("verify-mismatch", "목표 F29 · 확인 F27"), T);
        assertThat(withDetail.displayNote()).isEqualTo("목표 F29 · 확인 F27");

        ProvisioningHistory originOnly = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.flashOutcomeMeta("return-timeout", null), T);
        assertThat(originOnly.displayNote()).isEqualTo("return-timeout");

        ProvisioningHistory flashOpen = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("F29", 1L, "/task"));
        assertThat(flashOpen.displayNote()).isNull();

        ProvisioningHistory operator = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.OPERATOR_ORIGIN_META, T);
        assertThat(operator.displayNote()).isNull();

        ProvisioningHistory noMeta = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.NETWORK_ALLOCATING,
                ProvisioningStatus.SUCCEEDED, null, T);
        assertThat(noMeta.displayNote()).isNull();
    }

    @Test
    @DisplayName("굽기 결과 행의 문장에 큰따옴표, 역슬래시, 줄바꿈이 있어도 유효한 JSON 으로 적히고 되읽으면 원문이다")
    void flashOutcomeMeta_escapesSentence() {
        String sentence = "BIOS: BIOS 세팅 템플릿(표준 \"BIOS\" C:\\fw)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다.\n둘째 줄";

        String meta = ProvisioningHistory.flashOutcomeMeta("resolve-blocked", sentence);
        ProvisioningHistory row = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, meta, T);

        assertThat(ProvisioningHistory.storableMeta(meta)).isEqualTo(meta);   // JSON 이 아니면 문자열로 감싸져 달라진다
        assertThat(row.displayNote()).isEqualTo(sentence);
        assertThat(row.flashFailureReason()).isEqualTo("resolve-blocked");
    }

    @Test
    @DisplayName("굽기 결과 행의 종전 고정 문장은 이스케이프를 더한 뒤에도 글자 하나 다르지 않다")
    void flashOutcomeMeta_keepsPlainSentencesByteIdentical() {
        assertThat(ProvisioningHistory.flashOutcomeMeta("verify-mismatch", "목표 F29 · 확인 F27"))
                .isEqualTo("{\"origin\":\"verify-mismatch\",\"detail\":\"목표 F29 · 확인 F27\"}");
        assertThat(ProvisioningHistory.flashOutcomeMeta("power-off", "전원 차단(ForceOff) — 굽는 동안 꺼진 채 유지됩니다"))
                .isEqualTo("{\"origin\":\"power-off\",\"detail\":\"전원 차단(ForceOff) — 굽는 동안 꺼진 채 유지됩니다\"}");
        assertThat(ProvisioningHistory.flashOutcomeMeta("return-timeout", null))
                .isEqualTo("{\"origin\":\"return-timeout\",\"detail\":\"\"}");
    }

    @Test
    @DisplayName("E3.5-5-a F-2 — 게스트 원문 보고에 중첩된 raid.detail 은 사유가 아니다(최상위 키만 판독)")
    void displayNote_ignoresNestedKeysInRawReport() {
        String rawReport = "{\"boardSerial\":\"X\",\"disks\":[],\"raid\":{\"reason\":\"TOOL_MISSING\",\"detail\":\"storcli64 not found\"}}";
        ProvisioningHistory collecting = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.INFORMATION_COLLECTING, T);
        collecting.close(ProvisioningStatus.SUCCEEDED, rawReport, T);
        assertThat(collecting.displayNote()).isNull();

        ProvisioningHistory plain = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.INFORMATION_COLLECTING,
                ProvisioningStatus.SUCCEEDED, "not-json \"detail\":\"x\"", T);
        assertThat(plain.displayNote()).isNull();
    }

    @Test
    @DisplayName("E3.5-5-a F-1 — 사유가 없으면 관용 흡수 목록(filtered)을 한 줄로 잇는다 · 빈 목록은 null")
    void displayNote_fallsBackToAbsorbedList() {
        ProvisioningHistory absorbed = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.INFORMATION_PERSISTING,
                ProvisioningStatus.SUCCEEDED,
                "{\"filtered\":[\"raid(TOOL_MISSING)=storcli64/storcli not found\",\"boardSerial(duplicate)=ABC\"]}", T);
        assertThat(absorbed.displayNote())
                .isEqualTo("raid(TOOL_MISSING)=storcli64/storcli not found · boardSerial(duplicate)=ABC");

        ProvisioningHistory clean = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.INFORMATION_PERSISTING,
                ProvisioningStatus.SUCCEEDED, "{\"filtered\":[]}", T);
        assertThat(clean.displayNote()).isNull();
    }

    @Test
    @DisplayName("flashTargetMeta(name) — 이름은 name 키로만 실리고 target 은 버전 그대로다(R7 회귀 함정)")
    void nameDoesNotPolluteTarget() {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("BIOS 표준 이미지", "F29", 1L, "/task/2"));

        assertThat(row.flashResourceName()).isEqualTo("BIOS 표준 이미지");
        assertThat(row.flashTargetVersion()).isEqualTo("F29");
        assertThat(row.flashTaskPath()).isEqualTo("/task/2");
    }

    @Test
    @DisplayName("closeFlash — 이름 · 목표 · Task 경로가 닫힘을 지나도 살아남는다(E2-2 F-1 결)")
    void closePreservesNameAndTarget() {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("BIOS 표준 이미지", "F29", 1L, "/task/2"));

        row.closeFlash(ProvisioningStatus.SUCCEEDED, "flash-completed", "전송 완료", T.plusMinutes(2));

        assertThat(row.flashResourceName()).isEqualTo("BIOS 표준 이미지");
        assertThat(row.flashTargetVersion()).isEqualTo("F29");
        assertThat(row.flashFailureReason()).isEqualTo("flash-completed");
        assertThat(row.displayNote()).isEqualTo("전송 완료");
    }

    @Test
    @DisplayName("이름 없는 구 행 — name 은 null 이고 나머지 판독은 종전과 같다(호환)")
    void legacyMetaWithoutName() {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BMC_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/task/3"));

        assertThat(row.flashResourceName()).isNull();
        assertThat(row.flashTargetVersion()).isEqualTo("13.06.27");

        row.closeFlash(ProvisioningStatus.SUCCEEDED, "flash-completed", null, T.plusMinutes(2));
        assertThat(row.flashResourceName()).isNull();
        assertThat(row.flashTargetVersion()).isEqualTo("13.06.27");
    }

    @Test
    @DisplayName("close(HF11 CP5 F-1) — JSON 이 아닌 statusMeta 는 JSON 문자열로 감싸 저장(원문 보존 · status_meta CHECK 통과) · 유효 JSON 은 그대로")
    void close_wrapsNonJsonMeta() {
        GuestServer g = GuestServer.builder().id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();
        LocalDateTime at = LocalDateTime.of(2026, 9, 5, 19, 0);
        ProvisioningHistory raw = ProvisioningHistory.openRunning(g, ProvisioningPhaseStep.INFORMATION_COLLECTING, at);
        assertThat(raw.close(ProvisioningStatus.SUCCEEDED, "not json \"quoted\"", at.plusSeconds(1))).isTrue();
        assertThat(raw.getStatusMeta()).isEqualTo("\"not json \\\"quoted\\\"\"");
        assertThat(raw.displayNote()).isNull();

        ProvisioningHistory ok = ProvisioningHistory.openRunning(g, ProvisioningPhaseStep.INFORMATION_COLLECTING, at);
        ok.close(ProvisioningStatus.SUCCEEDED, "{\"detail\":\"fine\"}", at.plusSeconds(1));
        assertThat(ok.getStatusMeta()).isEqualTo("{\"detail\":\"fine\"}");
        assertThat(ok.displayNote()).isEqualTo("fine");

        ProvisioningHistory arr = ProvisioningHistory.openRunning(g, ProvisioningPhaseStep.INFORMATION_COLLECTING, at);
        arr.close(ProvisioningStatus.SUCCEEDED, "[1,2,3]", at.plusSeconds(1));
        assertThat(arr.getStatusMeta()).isEqualTo("[1,2,3]");   // 유효 JSON(객체 아님)은 그대로 — 파서가 해석 불가로 다룬다
        assertThat(ProvisioningHistory.storableMeta(null)).isNull();
        assertThat(ProvisioningHistory.storableMeta("")).isNull();      // R-O1 — 빈 본문도 CHECK 에 걸리므로 '메타 없음' 으로
        assertThat(ProvisioningHistory.storableMeta("   ")).isNull();
    }

    /** 기록의 상세에 들어올 수 있는 까다로운 글자를 모았다: 큰따옴표, 역슬래시, 탭, 줄바꿈, 한글. */
    private static final String TRICKY = "MS73 \"시험판\" C:\\fw\t줄\n바꿈";

    private static tools.jackson.databind.JsonNode json(String meta) {
        return new tools.jackson.databind.ObjectMapper().readTree(meta);
    }

    @Test
    @DisplayName("굽기 시작 기록: 이름, 버전, 작업 경로에 큰따옴표나 역슬래시나 줄바꿈이 있어도 JSON 이고 값이 그대로 읽힌다")
    void flashTargetMeta_survivesTrickyCharacters() {
        String meta = ProvisioningHistory.flashTargetMeta(TRICKY, "F46 \"rc\"", 3L, "/redfish/v1/Tasks/\"1\"");

        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T, meta);

        assertThat(row.flashResourceName()).isEqualTo(TRICKY);
        assertThat(row.flashTargetVersion()).isEqualTo("F46 \"rc\"");
        assertThat(row.flashTaskPath()).isEqualTo("/redfish/v1/Tasks/\"1\"");
        assertThat(json(meta).path("firmwareId").asLong()).isEqualTo(3L);
    }

    @ParameterizedTest(name = "{0} ({1})")
    @CsvSource({"SUCCEEDED, flash-completed", "FAILED, flash-timeout"})
    @DisplayName("굽기 종결 기록: 큰따옴표가 든 이름으로 연 기록을 완료로 닫든 실패로 닫든 JSON 객체이고 이름, 버전, 작업 경로, 결과 문장이 남는다")
    void closeFlash_survivesTrickyCharacters(ProvisioningStatus result, String reason) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                T, ProvisioningHistory.flashTargetMeta(TRICKY, "F46 \"rc\"", 3L, "/task/\"9\""));

        row.closeFlash(result, reason, "결과 \"문장\"\n둘째 줄", T.plusMinutes(2));

        // 닫을 때 JSON 이 아니면 문자열로 감싸 저장한다. 감싸지면 객체가 아니라서 아래 값들을 읽을 수 없다.
        assertThat(json(row.getStatusMeta()).isObject()).isTrue();
        assertThat(row.flashResourceName()).isEqualTo(TRICKY);
        assertThat(row.flashTargetVersion()).isEqualTo("F46 \"rc\"");
        assertThat(row.flashTaskPath()).isEqualTo("/task/\"9\"");
        assertThat(row.getStatus()).isEqualTo(result);
        assertThat(row.flashFailureReason()).isEqualTo(reason);
        assertThat(row.displayNote()).isEqualTo("결과 \"문장\"\n둘째 줄");
    }

    @Test
    @DisplayName("결과와 사건 기록, 자원 대기 시한 만료 기록: 문장과 요약에 큰따옴표가 있어도 JSON 이고 값이 그대로 읽힌다")
    void outcomeAndHoldTtlMeta_surviveTrickyCharacters() {
        String outcome = ProvisioningHistory.flashOutcomeMeta("verify-mismatch", "목표 F46, 읽은 값 \"F27\"\\");
        assertThat(json(outcome).path("origin").asString()).isEqualTo("verify-mismatch");
        assertThat(json(outcome).path("detail").asString()).isEqualTo("목표 F46, 읽은 값 \"F27\"\\");

        String expired = ProvisioningHistory.holdTtlMeta("BIOS=F46 \"rc\" BMC=13.06.27", java.time.Duration.ofHours(48));
        assertThat(json(expired).path("shortage").asString()).isEqualTo("BIOS=F46 \"rc\" BMC=13.06.27");
        assertThat(json(expired).path("ttl").asString()).isEqualTo("PT48H");
        ProvisioningHistory row = ProvisioningHistory.instant(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, expired, T);
        assertThat(row.isHoldTtlOrigin()).isTrue();
        assertThat(row.displayNote()).startsWith("자원 대기 시한(48시간)이 지나 실패했습니다.");
    }

    @Test
    @DisplayName("평범한 값으로 만든 기록은 종전 꼴을 지킨다. 닫은 굽기 행은 구운 펌웨어 id 를 함께 남긴다(U10)")
    void plainValuesKeepTheLegacyShape() {
        assertThat(ProvisioningHistory.flashTargetMeta("BIOS 표준 이미지", "F29", 1L, "/task/2"))
                .isEqualTo("{\"origin\":\"flash\",\"name\":\"BIOS 표준 이미지\",\"target\":\"F29\",\"firmwareId\":1,\"task\":\"/task/2\"}");
        assertThat(ProvisioningHistory.flashTargetMeta("13.06.27", 2L, null))
                .isEqualTo("{\"origin\":\"flash\",\"target\":\"13.06.27\",\"firmwareId\":2,\"task\":\"\"}");
        assertThat(ProvisioningHistory.flashOutcomeMeta("return-timeout", null))
                .isEqualTo("{\"origin\":\"return-timeout\",\"detail\":\"\"}");
        assertThat(ProvisioningHistory.holdTtlMeta("BIOS=MARKER_MISSING BMC=13.06.27", java.time.Duration.ofHours(48)))
                .isEqualTo("{\"origin\":\"hold-ttl\",\"ttl\":\"PT48H\",\"shortage\":\"BIOS=MARKER_MISSING BMC=13.06.27\","
                        + "\"detail\":\"자원 대기 시한(48시간)이 지나 실패했습니다. 자원을 되살린 뒤 재시도해야 합니다.\"}");

        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("BIOS 표준 이미지", "F29", 1L, "/task/2"));
        row.closeFlash(ProvisioningStatus.SUCCEEDED, "flash-completed", "굽기 완료", T.plusMinutes(2));
        assertThat(row.getStatusMeta())
                .isEqualTo("{\"origin\":\"flash-completed\",\"detail\":\"굽기 완료\",\"name\":\"BIOS 표준 이미지\",\"firmwareId\":1,\"target\":\"F29\",\"task\":\"/task/2\"}");
        // 닫힌 뒤에도 구운 펌웨어 id 가 남는다. BIOS 설정이 그 펌웨어로 템플릿을 고른다(U10).
        assertThat(row.flashFirmwareId()).isEqualTo(1L);

        // 이름 없이 연 옛 기록을 닫으면 이름 키가 생기지 않는다.
        ProvisioningHistory legacy = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BMC_UPDATING,
                T, ProvisioningHistory.flashTargetMeta("13.06.27", 2L, "/task/3"));
        legacy.closeFlash(ProvisioningStatus.FAILED, "flash-exception", null, T.plusMinutes(2));
        assertThat(legacy.getStatusMeta())
                .isEqualTo("{\"origin\":\"flash-exception\",\"detail\":\"\",\"firmwareId\":2,\"target\":\"13.06.27\",\"task\":\"/task/3\"}");

        // 굽기 대상이 없는 행을 닫으면 사유와 문장만 남는다.
        ProvisioningHistory bare = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T);
        bare.closeFlash(ProvisioningStatus.FAILED, "flash-exception", "굽기 요청이 받아들여지지 않았습니다", T.plusMinutes(2));
        assertThat(bare.getStatusMeta())
                .isEqualTo("{\"origin\":\"flash-exception\",\"detail\":\"굽기 요청이 받아들여지지 않았습니다\"}");
    }

    @Test
    @DisplayName("작업 경로: 열어 둔 굽기 시작 기록에 적으면, 요청 뒤에 기록하던 때의 시작 기록과 글자까지 같다")
    void assignFlashTask_matchesTheLegacyStartRow() {
        ProvisioningHistory named = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("MS73-HB1 BIOS", "F46", 3L, null));
        ProvisioningHistory unnamed = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BMC_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("13.06.27", 1L, null));

        assertThat(named.assignFlashTask("/redfish/v1/TaskService/TaskMonitors/14")).isTrue();
        assertThat(unnamed.assignFlashTask("/redfish/v1/TaskService/TaskMonitors/15")).isTrue();

        assertThat(named.getStatusMeta()).isEqualTo(
                "{\"origin\":\"flash\",\"name\":\"MS73-HB1 BIOS\",\"target\":\"F46\",\"firmwareId\":3,\"task\":\"/redfish/v1/TaskService/TaskMonitors/14\"}");
        assertThat(unnamed.getStatusMeta()).isEqualTo(
                "{\"origin\":\"flash\",\"target\":\"13.06.27\",\"firmwareId\":1,\"task\":\"/redfish/v1/TaskService/TaskMonitors/15\"}");
        assertThat(named.flashTaskPath()).isEqualTo("/redfish/v1/TaskService/TaskMonitors/14");
    }

    @Test
    @DisplayName("작업 경로: 이름과 경로에 큰따옴표나 줄바꿈이 있어도 JSON 이 되고 같은 값이 나온다")
    void assignFlashTask_survivesTrickyCharacters() {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta(TRICKY, "F46 \"rc\"", 3L, null));

        row.assignFlashTask("/task/\"9\"\n");

        assertThat(json(row.getStatusMeta()).isObject()).isTrue();
        assertThat(row.flashResourceName()).isEqualTo(TRICKY);
        assertThat(row.flashTargetVersion()).isEqualTo("F46 \"rc\"");
        assertThat(row.flashTaskPath()).isEqualTo("/task/\"9\"\n");
    }

    @Test
    @DisplayName("작업 경로: 닫힌 굽기 기록과 굽기 시작 기록이 아닌 기록에는 적지 않는다")
    void assignFlashTask_leavesOtherRowsUntouched() {
        ProvisioningHistory closed = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T,
                ProvisioningHistory.flashTargetMeta("F46", 3L, "/task/1"));
        closed.closeFlash(ProvisioningStatus.SUCCEEDED, "flash-completed", "굽기 완료", T.plusMinutes(1));
        String closedMeta = closed.getStatusMeta();
        ProvisioningHistory setting = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_SETTING, T,
                "{\"origin\":\"setting\"}");
        ProvisioningHistory bare = ProvisioningHistory.openRunning(server(), ProvisioningPhaseStep.BIOS_UPDATING, T);

        assertThat(closed.assignFlashTask("/task/2")).isFalse();
        assertThat(setting.assignFlashTask("/task/2")).isFalse();
        assertThat(bare.assignFlashTask("/task/2")).isFalse();

        assertThat(closed.getStatusMeta()).isEqualTo(closedMeta);
        assertThat(setting.getStatusMeta()).isEqualTo("{\"origin\":\"setting\"}");
        assertThat(bare.getStatusMeta()).isNull();
    }
}
