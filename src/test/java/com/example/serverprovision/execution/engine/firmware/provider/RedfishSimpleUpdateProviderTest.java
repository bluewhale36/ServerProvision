package com.example.serverprovision.execution.engine.firmware.provider;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.IdentityFailure;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FlashRequestOutcome;
import com.example.serverprovision.execution.engine.firmware.FlashTaskLookup;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.global.redfish.RedfishError;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.global.redfish.RedfishRequestFate;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.global.redfish.RedfishUpdateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * E2-2 — Redfish 흐름 구현. 실측(E0-4-2) 응답 모양을 그대로 넣어 판독을 고정한다.
 *
 * <p>신원 확인이 <b>표준 필드가 아니라 벤더 확장 필드</b>를 읽는 것이 이 시험의 요점이다 —
 * 실측에서 표준 {@code SerialNumber} · {@code PartNumber} · {@code SKU} 는 전부 더미였고
 * 실제 보드 시리얼은 OEM 노드에만 있었다.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedfishSimpleUpdateProviderTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final RedfishTarget TARGET = new RedfishTarget("10.10.0.51", "QG260700082");

    @Mock RedfishUpdateService updateService;
    @InjectMocks RedfishSimpleUpdateProvider provider;

    @Test
    @DisplayName("지원 판정 — BMC 가 검출되지 않은 게스트는 이 흐름으로 다룰 수 없다(D-6)")
    void supports_requiresBmc() {
        assertThat(provider.supports(null, GuestServerDetail.builder().build())).isFalse();
        assertThat(provider.supports(null,
                GuestServerDetail.builder().bmcIp(IpAddressVO.of("10.10.0.51")).build())).isTrue();
    }

    @Test
    @DisplayName("신원 — 벤더 확장 필드의 보드 시리얼로 대조한다(표준 필드는 실측에서 더미였다)")
    void verifyIdentity_readsOemField() {
        given(updateService.chassis(any())).willReturn(JSON.readTree("""
                {"SerialNumber":"01234567890123456789AB","PartNumber":"01234567",
                 "Oem":{"GBTChassisOemProperty":{"Board Serial Number":"QG260700082"}}}"""));

        assertThat(provider.verifyIdentity(TARGET, "QG260700082")).isEqualTo(BmcIdentity.MATCHED);
    }

    @Test
    @DisplayName("신원 — 다른 장비가 답하면 불일치다(자동 재시도가 그 장비를 계속 건드리지 않게)")
    void verifyIdentity_detectsOtherDevice() {
        given(updateService.chassis(any())).willReturn(JSON.readTree("""
                {"Oem":{"GBTChassisOemProperty":{"Board Serial Number":"QG260700131"}}}"""));

        assertThat(provider.verifyIdentity(TARGET, "QG260700082")).isEqualTo(BmcIdentity.MISMATCHED);
    }

    @Test
    @DisplayName("신원 — 응답이 없으면 도달 불가다(불일치와 달리 기다리면 풀릴 수 있다)")
    void verifyIdentity_unreachableWhenNoAnswer() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 실패", null))
                .given(updateService).chassis(any());

        assertThat(provider.verifyIdentity(TARGET, "QG260700082")).isEqualTo(BmcIdentity.UNREACHABLE);
    }

    @Test
    @DisplayName("신원 — 대조 기준이 없으면 확인했다고 말할 수 없다(굽지 않는다)")
    void verifyIdentity_noExpectedSerialIsUnreachable() {
        assertThat(provider.verifyIdentity(TARGET, null)).isEqualTo(BmcIdentity.UNREACHABLE);
        assertThat(provider.verifyIdentity(TARGET, "  ")).isEqualTo(BmcIdentity.UNREACHABLE);
    }

    @Test
    @DisplayName("Task 판독 — 실측 전이(New → Running → Completed)와 Exception 을 우리 어휘로 옮긴다")
    void pollTask_mapsVendorStates() {
        given(updateService.task(any(), any())).willReturn(JSON.readTree("{\"TaskState\":\"Running\"}"));
        assertThat(provider.pollTask(TARGET, "/redfish/v1/TaskService/Tasks/2")).isEqualTo(FlashTaskState.RUNNING);

        given(updateService.task(any(), any())).willReturn(JSON.readTree("{\"TaskState\":\"New\"}"));
        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.RUNNING);

        given(updateService.task(any(), any())).willReturn(JSON.readTree("{\"TaskState\":\"Completed\"}"));
        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.COMPLETED);

        // 실패 증거 있는 Exception(실측 — 즉시 거부 사례): TaskStatus Warning + FirmwareUpdateFailed
        given(updateService.task(any(), any())).willReturn(JSON.readTree(
                "{\"TaskState\":\"Exception\",\"TaskStatus\":\"Warning\","
                        + "\"Messages\":[{\"MessageId\":\"UpdateService.1.0.FirmwareUpdateFailed\"}]}"));
        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.FAILED);
    }

    @Test
    @DisplayName("Task 판독 — 증거 없는 Exception(TaskStatus OK · 실패 메시지 없음)은 추적 단절이다: 축을 닫고 검증에 맡긴다(2026-08-25 실기 — 성공한 BMC flash 를 실패로 오판)")
    void pollTask_exceptionWithoutEvidence_isTrackingLossNotFailure() {
        given(updateService.task(any(), any())).willReturn(JSON.readTree(
                "{\"TaskState\":\"Exception\",\"TaskStatus\":\"OK\","
                        + "\"Messages\":[{\"MessageId\":\"UpdateService.1.0.StartFirmwareUpdate\"}]}"));

        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.COMPLETED);
    }

    @Test
    @DisplayName("Task 판독 — 조회 실패는 실패가 아니라 도달 불가다(BMC 재기동 구간을 뒤집지 않는다)")
    void pollTask_unreachableOnError() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 실패", null))
                .given(updateService).task(any(), any());

        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.UNREACHABLE);
    }

    @Test
    @DisplayName("Task 판독 — TaskMonitor 소멸(404)이면 같은 번호의 Tasks/N 이 최종 상태를 답한다(2026-08-25 실기 결함)")
    void pollTask_monitorGone_fallsBackToTaskResource() {
        String monitorPath = "/redfish/v1/TaskService/TaskMonitors/2";
        String taskResourcePath = "/redfish/v1/TaskService/Tasks/2";
        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "리소스 부재(404)", null))
                .given(updateService).task(TARGET, monitorPath);
        given(updateService.task(TARGET, taskResourcePath))
                .willReturn(JSON.readTree("{\"TaskState\":\"Exception\",\"TaskStatus\":\"Warning\"}"));

        assertThat(provider.pollTask(TARGET, monitorPath)).isEqualTo(FlashTaskState.FAILED);
    }

    @Test
    @DisplayName("Task 판독 — TaskMonitor 소멸 후 Tasks/N 판독까지 실패하면 닫지 않고 기다린다(시한이 덮는다). BMC 가 답은 했으므로 닿지 못한 것으로 세지 않는다")
    void pollTask_monitorGone_taskResourceAlsoFails_unreadable() {
        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "리소스 부재(404)", null))
                .given(updateService).task(any(), any());

        assertThat(provider.pollTask(TARGET, "/redfish/v1/TaskService/TaskMonitors/2"))
                .isEqualTo(FlashTaskState.UNREADABLE);
    }

    @Test
    @DisplayName("Task 판독 — Monitor 번호 ≠ Task Id 면 컬렉션의 최신 UpdateService Task 로 판정(2026-08-27 실기: Monitor 12 · Task 11)")
    void pollTask_monitorNumberMismatch_fallsBackToLatestCollectionTask() {
        String monitor = "/redfish/v1/TaskService/TaskMonitors/12";
        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "404", null)).given(updateService).task(TARGET, monitor);
        willThrow(new RedfishRequestException(RedfishError.NOT_FOUND, "404", null)).given(updateService).task(TARGET, "/redfish/v1/TaskService/Tasks/12");
        given(updateService.task(TARGET, "/redfish/v1/TaskService/Tasks")).willReturn(JSON.readTree(
                "{\"Members\":[{\"@odata.id\":\"/redfish/v1/TaskService/Tasks/9\"},{\"@odata.id\":\"/redfish/v1/TaskService/Tasks/11\"},{\"@odata.id\":\"/redfish/v1/TaskService/Tasks/10\"}]}"));
        given(updateService.task(TARGET, "/redfish/v1/TaskService/Tasks/11")).willReturn(JSON.readTree(
                "{\"Name\":\"Update Service Task\",\"TaskState\":\"Completed\",\"TaskStatus\":\"OK\"}"));

        assertThat(provider.pollTask(TARGET, monitor)).isEqualTo(FlashTaskState.COMPLETED);
    }

    @Test
    @DisplayName("Task 판독: 조회로 찾아 적은 Task 경로가 사라져도(404) 컬렉션의 최신 갱신 Task 로 마지막 상태를 읽는다")
    void pollTask_taskPathGone_fallsBackToLatestCollectionTask() {
        String gone = COLLECTION + "/7";
        willThrow(notFound()).given(updateService).task(TARGET, gone);
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(8));
        given(updateService.task(TARGET, COLLECTION + "/8")).willReturn(task(8, "Update Service Task", "Completed"));

        assertThat(provider.pollTask(TARGET, gone)).isEqualTo(FlashTaskState.COMPLETED);
    }

    @Test
    @DisplayName("Task 판독: 사라진 Task 경로 뒤의 최신 Task 가 펌웨어 갱신이 아니면 판정에 쓰지 않는다")
    void pollTask_taskPathGone_foreignLatestIsNotUsed() {
        String gone = COLLECTION + "/7";
        willThrow(notFound()).given(updateService).task(TARGET, gone);
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(8));
        given(updateService.task(TARGET, COLLECTION + "/8")).willReturn(task(8, "Power Reset Task", "Completed"));

        assertThat(provider.pollTask(TARGET, gone)).isEqualTo(FlashTaskState.UNREADABLE);
    }

    @Test
    @DisplayName("Task 판독: 사라진 Task 경로보다 번호가 작은 갱신 Task 만 남았으면 판정에 쓰지 않는다. 앞선 굽기의 Task 다")
    void pollTask_taskPathGone_olderUpdateTaskIsNotUsed() {
        String gone = COLLECTION + "/12";
        willThrow(notFound()).given(updateService).task(TARGET, gone);
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(10, 11));
        given(updateService.task(TARGET, COLLECTION + "/11")).willReturn(task(11, "Update Service Task", "Killed"));

        // 앞선 굽기가 실패했다고 이번 굽기를 실패로 닫으면 굽는 중일 수 있는 서버의 잠금이 풀린다.
        assertThat(provider.pollTask(TARGET, gone)).isEqualTo(FlashTaskState.UNREADABLE);

        given(updateService.task(TARGET, COLLECTION + "/11")).willReturn(task(11, "Update Service Task", "Completed"));
        assertThat(provider.pollTask(TARGET, gone)).isEqualTo(FlashTaskState.UNREADABLE);
    }

    // ---- 굽기 요청의 결과 셋 --------------------------------------------------

    @Test
    @DisplayName("굽기 요청: 2xx 와 작업 경로를 받으면 접수다")
    void startFlash_acceptedWithTaskPath() {
        given(updateService.simpleUpdate(any(), any(), any())).willReturn(Optional.of(COLLECTION + "/3"));

        assertThat(provider.startFlash(TARGET, FirmwareAxis.BIOS, "http://server/image.RBU"))
                .isEqualTo(new FlashRequestOutcome.Accepted(COLLECTION + "/3"));
    }

    @Test
    @DisplayName("굽기 요청: 2xx 인데 작업 경로가 없으면 미수신이다. BMC 는 굽기를 시작했을 수 있다")
    void startFlash_noTaskPathIsUnanswered() {
        given(updateService.simpleUpdate(any(), any(), any())).willReturn(Optional.empty());

        assertThat(provider.startFlash(TARGET, FirmwareAxis.BIOS, "http://server/image.RBU"))
                .isInstanceOf(FlashRequestOutcome.Unanswered.class);
    }

    @Test
    @DisplayName("굽기 요청: 요청이 적용되지 않은 것이 확실한 실패만 거절이다")
    void startFlash_notAppliedIsRefused() {
        willThrow(new RedfishRequestException(RedfishError.PROTOCOL, "POST 거절(400)", null, RedfishRequestFate.NOT_APPLIED))
                .given(updateService).simpleUpdate(any(), any(), any());

        assertThat(provider.startFlash(TARGET, FirmwareAxis.BIOS, "http://server/image.RBU"))
                .isInstanceOf(FlashRequestOutcome.Refused.class);
    }

    @Test
    @DisplayName("굽기 요청: 연결 실패, 읽기 시한 초과, 5xx 처럼 적용됐는지 모르는 실패는 미수신이다")
    void startFlash_unknownFateIsUnanswered() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "읽기 시한 초과", null))
                .given(updateService).simpleUpdate(any(), any(), any());
        assertThat(provider.startFlash(TARGET, FirmwareAxis.BIOS, "http://server/image.RBU"))
                .isInstanceOf(FlashRequestOutcome.Unanswered.class);

        willThrow(new RedfishRequestException(RedfishError.PROTOCOL, "POST 거절(500)", null))
                .given(updateService).simpleUpdate(any(), any(), any());
        assertThat(provider.startFlash(TARGET, FirmwareAxis.BIOS, "http://server/image.RBU"))
                .isInstanceOf(FlashRequestOutcome.Unanswered.class);
    }

    // ---- 진행 중인 갱신 Task 조회 ---------------------------------------------

    @Test
    @DisplayName("조회: 진행 중이고 이름이 갱신인 Task 를 번호가 큰 것부터 찾아 그 경로를 준다")
    void lookup_findsTheNewestActiveUpdateTask() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(5, 6, 7));
        given(updateService.task(TARGET, COLLECTION + "/7")).willReturn(task(7, "Power Reset Task", "Completed"));
        given(updateService.task(TARGET, COLLECTION + "/6")).willReturn(task(6, "Update Service Task", "Running"));

        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.found(COLLECTION + "/6"));
        // 찾았으면 더 오래된 Task 는 읽지 않는다.
        verify(updateService, never()).task(TARGET, COLLECTION + "/5");
    }

    @Test
    @DisplayName("조회: New, Starting, Pending 도 진행 중이다")
    void lookup_everyActiveStateCounts() {
        for (String state : new String[]{"New", "Starting", "Pending"}) {
            given(updateService.task(TARGET, COLLECTION)).willReturn(members(3));
            given(updateService.task(TARGET, COLLECTION + "/3")).willReturn(task(3, "Update Service Task", state));

            assertThat(provider.findActiveFlashTask(TARGET)).as(state).isEqualTo(FlashTaskLookup.found(COLLECTION + "/3"));
        }
    }

    @Test
    @DisplayName("조회: 목록을 모두 읽었고 전부 끝난 Task 면 진행 중인 Task 없음이다. Task 가 하나도 없어도 같다")
    void lookup_allFinishedIsNoneActive() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(1, 2, 3, 4));
        given(updateService.task(TARGET, COLLECTION + "/1")).willReturn(task(1, "Update Service Task", "Completed"));
        given(updateService.task(TARGET, COLLECTION + "/2")).willReturn(task(2, "Update Service Task", "Exception"));
        given(updateService.task(TARGET, COLLECTION + "/3")).willReturn(task(3, "Power Reset Task", "Killed"));
        given(updateService.task(TARGET, COLLECTION + "/4")).willReturn(task(4, "Power Reset Task", "Cancelled"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.noneActive());

        given(updateService.task(TARGET, COLLECTION)).willReturn(members());
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.noneActive());
    }

    @Test
    @DisplayName("조회: 이름이 갱신이 아닌 진행 중 Task 가 있으면 판정 불가다. 이름이 다른 굽기일 수 있다")
    void lookup_foreignActiveTaskIsUndetermined() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(1, 2));
        given(updateService.task(TARGET, COLLECTION + "/2")).willReturn(task(2, "Some Vendor Job", "Running"));
        given(updateService.task(TARGET, COLLECTION + "/1")).willReturn(task(1, "Update Service Task", "Completed"));

        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());
    }

    @Test
    @DisplayName("조회: 모르는 상태 값의 Task 가 있으면 판정 불가다. 상태 값이 없는 것도 같다")
    void lookup_unknownStateIsUndetermined() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(1));
        given(updateService.task(TARGET, COLLECTION + "/1")).willReturn(task(1, "Update Service Task", "Suspended"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());

        given(updateService.task(TARGET, COLLECTION + "/1")).willReturn(JSON.readTree("{\"Name\":\"Update Service Task\"}"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());
    }

    @Test
    @DisplayName("조회: 연결하지 못해 목록을 읽지 못하면 연결 실패로 가른다. 굽는 중인지는 모른다. Members 가 없는 응답은 판정 불가다")
    void lookup_unreadableCollectionIsUndetermined() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 실패", null))
                .given(updateService).task(TARGET, COLLECTION);
        FlashTaskLookup notConnected = provider.findActiveFlashTask(TARGET);
        assertThat(notConnected).isEqualTo(FlashTaskLookup.notConnected());
        assertThat(notConnected.provesIdle()).isFalse();
        assertThat(notConnected.activeTaskPath()).isEmpty();

        org.mockito.Mockito.reset(updateService);
        given(updateService.task(TARGET, COLLECTION)).willReturn(JSON.readTree("{}"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());
    }

    @Test
    @DisplayName("조회: 멤버 하나를 읽지 못하면 그 자리에서 판정 불가로 끝낸다. 나머지를 읽느라 워커를 붙잡지 않는다")
    void lookup_unreadableMemberStopsAtOnce() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(1, 2, 3));
        given(updateService.task(TARGET, COLLECTION + "/3")).willReturn(task(3, "Update Service Task", "Completed"));
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "읽기 시한 초과", null))
                .given(updateService).task(TARGET, COLLECTION + "/2");

        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.notConnected());
        verify(updateService, never()).task(TARGET, COLLECTION + "/1");
    }

    @Test
    @DisplayName("조회: 멤버가 상한 32 개보다 많으면 '없음' 을 내지 않는다. 읽은 32 개 안에 진행 중인 갱신 Task 가 있으면 찾음이다")
    void lookup_overTheLimitNeverProvesIdle() {
        int[] numbers = IntStream.rangeClosed(1, 33).toArray();
        given(updateService.task(TARGET, COLLECTION)).willReturn(members(numbers));
        given(updateService.task(any(), org.mockito.ArgumentMatchers.startsWith(COLLECTION + "/")))
                .willReturn(task(0, "Update Service Task", "Completed"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());
        // 가장 오래된 하나는 읽지 않았다.
        verify(updateService, never()).task(TARGET, COLLECTION + "/1");

        given(updateService.task(TARGET, COLLECTION + "/33")).willReturn(task(33, "Update Service Task", "Running"));
        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.found(COLLECTION + "/33"));
    }

    @Test
    @DisplayName("조회: 목록이 여러 쪽으로 나뉘어 오면 '없음' 을 내지 않는다. 다음 쪽의 Task 는 읽지 않았다")
    void lookup_pagedCollectionNeverProvesIdle() {
        given(updateService.task(TARGET, COLLECTION)).willReturn(JSON.readTree(
                "{\"Members\":[{\"@odata.id\":\"" + COLLECTION + "/1\"}],\"Members@odata.nextLink\":\"" + COLLECTION + "?$skip=1\"}"));
        given(updateService.task(TARGET, COLLECTION + "/1")).willReturn(task(1, "Update Service Task", "Completed"));

        assertThat(provider.findActiveFlashTask(TARGET)).isEqualTo(FlashTaskLookup.undetermined());
    }

    private static final String COLLECTION = "/redfish/v1/TaskService/Tasks";

    private static RedfishRequestException notFound() {
        return new RedfishRequestException(RedfishError.NOT_FOUND, "리소스 부재(404)", null, RedfishRequestFate.NOT_APPLIED);
    }

    private static tools.jackson.databind.JsonNode members(int... numbers) {
        return JSON.readTree("{\"Members\":[" + IntStream.of(numbers)
                .mapToObj(number -> "{\"@odata.id\":\"" + COLLECTION + "/" + number + "\"}")
                .collect(Collectors.joining(",")) + "]}");
    }

    private static tools.jackson.databind.JsonNode task(int number, String name, String state) {
        return JSON.readTree("{\"@odata.id\":\"" + COLLECTION + "/" + number + "\",\"Name\":\"" + name
                + "\",\"TaskState\":\"" + state + "\",\"TaskStatus\":\"OK\"}");
    }

    @Test
    @DisplayName("버전 판독 — 인벤토리 멤버의 Version 을 읽는다(실측 응답 모양)")
    void readVersion_readsInventory() {
        given(updateService.firmwareInventory(any(), any())).willReturn(JSON.readTree(
                "{\"Id\":\"BIOS\",\"Version\":\"F29\",\"Updateable\":true}"));

        assertThat(provider.readVersion(TARGET, FirmwareAxis.BIOS)).contains("F29");
    }

    @Test
    @DisplayName("버전 판독 — Version 이 비어 있으면 읽지 못한 것으로 본다(BIOS2 가 그런 모양이었다)")
    void readVersion_blankIsEmpty() {
        given(updateService.firmwareInventory(any(), any())).willReturn(JSON.readTree(
                "{\"Id\":\"BIOS2\",\"Updateable\":true}"));

        assertThat(provider.readVersion(TARGET, FirmwareAxis.BIOS)).isEmpty();
    }

    @Test
    @DisplayName("버전 판독 — BMC 축은 Managers/Self.FirmwareVersion 을 읽는다(13.06.27 부터 인벤토리가 빈 껍데기 — 2026-08-25 실기)")
    void readVersion_bmcReadsManagerFirmwareVersion() {
        given(updateService.manager(any())).willReturn(JSON.readTree(
                "{\"Id\":\"Self\",\"FirmwareVersion\":\"13.06.27\"}"));

        assertThat(provider.readVersion(TARGET, FirmwareAxis.BMC)).contains("13.06.27");
        verify(updateService, never()).firmwareInventory(any(), any());
    }

    // ==== HF48-1 — 신원을 확인하지 못한 까닭 ====================================

    @Test
    @DisplayName("신원 까닭: 연결하지 못한 것만 연결 실패다. 인증 거절과 오류 응답은 BMC 가 답한 것이다")
    void checkIdentity_separatesNotConnectedFromAnswered() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 실패", null))
                .given(updateService).chassis(any());
        assertThat(provider.checkIdentity(TARGET, "QG260700082").failure()).isEqualTo(IdentityFailure.NOT_CONNECTED);

        org.mockito.Mockito.reset(updateService);
        willThrow(new RedfishRequestException(RedfishError.AUTH_FAILED, "거절", null))
                .given(updateService).chassis(any());
        assertThat(provider.checkIdentity(TARGET, "QG260700082").failure())
                .isEqualTo(IdentityFailure.RESPONDED_WITHOUT_IDENTITY);

        org.mockito.Mockito.reset(updateService);
        willThrow(new RedfishRequestException(RedfishError.PROTOCOL, "500", null))
                .given(updateService).chassis(any());
        assertThat(provider.checkIdentity(TARGET, "QG260700082"))
                .isEqualTo(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY));
    }

    @Test
    @DisplayName("신원 까닭: 연결과 자격의 실패는 화면 문장을 싣고, 그 읽기만의 오류는 싣지 않는다")
    void checkIdentity_carriesCauseOnlyForLastingFailures() {
        willThrow(new RedfishRequestException(RedfishError.CONNECT_FAILED, "연결 실패", null))
                .given(updateService).chassis(any());
        assertThat(provider.checkIdentity(TARGET, "QG260700082")).isEqualTo(IdentityCheck.unreachable(
                IdentityFailure.NOT_CONNECTED, RedfishError.CONNECT_FAILED.getUserMessage()));

        org.mockito.Mockito.reset(updateService);
        willThrow(new RedfishRequestException(RedfishError.AUTH_FAILED, "거절", null))
                .given(updateService).chassis(any());
        assertThat(provider.checkIdentity(TARGET, "QG260700082")).isEqualTo(IdentityCheck.unreachable(
                IdentityFailure.RESPONDED_WITHOUT_IDENTITY, RedfishError.AUTH_FAILED.getUserMessage()));

        for (RedfishError resourceOnly : java.util.List.of(RedfishError.NOT_FOUND, RedfishError.PRECONDITION_FAILED,
                RedfishError.PROTOCOL)) {
            org.mockito.Mockito.reset(updateService);
            willThrow(new RedfishRequestException(resourceOnly, "오류", null)).given(updateService).chassis(any());
            assertThat(provider.checkIdentity(TARGET, "QG260700082").cause()).as(resourceOnly.name()).isNull();
        }
    }

    @Test
    @DisplayName("신원 까닭: 대조할 시리얼이 없으면 요청을 보내지 않고, 응답의 시리얼이 비었으면 답은 받은 것이다")
    void checkIdentity_missingSerials() {
        assertThat(provider.checkIdentity(TARGET, " "))
                .isEqualTo(IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL));
        verify(updateService, never()).chassis(any());

        given(updateService.chassis(any())).willReturn(JSON.readTree("{}"));
        assertThat(provider.checkIdentity(TARGET, "QG260700082"))
                .isEqualTo(IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY));
    }

    @Test
    @DisplayName("신원 까닭: 맞음과 다른 장비의 답은 까닭이 없고, 기존 판정과 같은 결과다")
    void checkIdentity_matchedAndMismatched() {
        given(updateService.chassis(any())).willReturn(JSON.readTree("""
                {"Oem":{"GBTChassisOemProperty":{"Board Serial Number":"QG260700082"}}}"""));

        assertThat(provider.checkIdentity(TARGET, "QG260700082")).isEqualTo(IdentityCheck.matched());
        assertThat(provider.checkIdentity(TARGET, "QG260700131")).isEqualTo(IdentityCheck.mismatched());
        assertThat(provider.verifyIdentity(TARGET, "QG260700131")).isEqualTo(BmcIdentity.MISMATCHED);
    }

    @Test
    @DisplayName("HF48-1 Task 판독: BMC 가 오류로 답한 것은 닿지 못한 것이 아니다. 기다리는 판정은 같고 접촉 기록만 다르다")
    void pollTask_errorAnswerIsUnreadableNotUnreachable() {
        willThrow(new RedfishRequestException(RedfishError.PROTOCOL, "서버 오류(503)", null))
                .given(updateService).task(any(), any());
        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.UNREADABLE);

        willThrow(new RedfishRequestException(RedfishError.AUTH_FAILED, "인증 거절(401)", null))
                .given(updateService).task(any(), any());
        assertThat(provider.pollTask(TARGET, "/x")).isEqualTo(FlashTaskState.UNREADABLE);

        assertThat(FlashTaskState.UNREADABLE.isTerminal()).isFalse();
        assertThat(FlashTaskState.UNREADABLE.getReasonCode()).isEqualTo(FlashTaskState.UNREACHABLE.getReasonCode());
        assertThat(FlashTaskState.UNREADABLE.getContactEffect())
                .isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactEffect.REACHED);
        assertThat(FlashTaskState.UNREACHABLE.getContactEffect())
                .isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactEffect.UNREACHED);
    }
}
