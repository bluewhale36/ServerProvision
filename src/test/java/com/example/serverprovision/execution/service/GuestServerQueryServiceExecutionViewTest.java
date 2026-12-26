package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.dto.response.GuestServerSummaryResponse;
import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.WorkerObservations;
import com.example.serverprovision.execution.engine.firmware.AxisFlashState;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolution;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import com.example.serverprovision.execution.engine.firmware.FirmwareResolutionProvider;
import com.example.serverprovision.execution.engine.raid.RaidConfigurationResolutionProvider;
import com.example.serverprovision.execution.repository.RaidVolumeRepository;
import com.example.serverprovision.execution.engine.firmware.AxisResolution;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.firmware.FlashTimeoutPolicy;
import com.example.serverprovision.execution.engine.phase.HoldTtlPolicy;
import com.example.serverprovision.execution.engine.setting.BiosSettingTarget;
import com.example.serverprovision.execution.engine.setting.SettingLedger;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.repository.HostNicBindingRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.execution.repository.ProvisioningProgressRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * E2-4 — 집행 현황의 화면 파생(구간 진리표 · 설정 축 국면 · 사유 · 대기 사유 · 목록 배지 재료).
 * 판정 재료는 원장 · progress 뿐이고 기점 · 시한은 엔진과 같은 식이어야 한다(D-3).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GuestServerQueryServiceExecutionViewTest {

    @Mock GuestServerRepository guestServerRepository;
    @Mock GuestServerDetailRepository detailRepository;
    @Mock HostNicBindingRepository nicRepository;
    @Mock ProvisioningProgressRepository progressRepository;
    @Mock ProvisioningHistoryRepository historyRepository;
    @Mock FirmwareResolutionProvider firmwareResolutionProvider;
    @Mock RaidConfigurationResolutionProvider raidConfigurationResolutionProvider;
    @Mock RaidVolumeRepository raidVolumeRepository;
    @Mock HoldTtlPolicy holdTtlPolicy;
    @Mock RetryPolicy retryPolicy;
    @Mock ProvisioningHistoryRecorder recorder;

    private GuestServerQueryService service;
    private SettingLedger settingLedger;
    private final WorkerObservations observations = new WorkerObservations();
    private final com.example.serverprovision.execution.engine.WorkerStallBoard stallBoard =
            new com.example.serverprovision.execution.engine.WorkerStallBoard(event -> { });

    private final com.example.serverprovision.execution.engine.firmware.BmcContactBoard contactBoard =
            new com.example.serverprovision.execution.engine.firmware.BmcContactBoard(new MockEnvironment());
    /** 굽기 수단. 실물처럼 BMC 주소가 있는 서버만 지원한다. 화면은 이 수단을 부르지 않고 있는지만 본다. */
    private final com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider flashProvider =
            org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider.class,
                    inv -> "supports".equals(inv.getMethod().getName())
                            ? Boolean.valueOf(inv.getArgument(1) != null
                                    && ((com.example.serverprovision.execution.entity.GuestServerDetail) inv.getArgument(1)).getBmcIp() != null)
                            : org.mockito.Mockito.RETURNS_DEFAULTS.answer(inv));

    private final LocalDateTime now = LocalDateTime.now();
    private final GuestServer server = GuestServer.builder()
            .id(UUID.randomUUID()).systemUUID(UUID.randomUUID()).build();

    /** 구간의 시한까지 남은 분. 화면 표기가 아니라 시한 시각으로 잰다. */
    private long minutesLeft(GuestServerDetailResponse detail) {
        return java.time.Duration.between(now, detail.firmwareFlash().timedWait().deadline()).toMinutes();
    }

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(holdTtlPolicy.ttl()).thenReturn(java.time.Duration.ofHours(48));
        settingLedger = new SettingLedger(recorder, new ObjectMapper());
        given(recorder.openRunning(any(), any(), any(), any())).willAnswer(inv -> ProvisioningHistory.openRunning(
                inv.getArgument(0), inv.getArgument(1), inv.getArgument(2), inv.getArgument(3)));
        service = new GuestServerQueryService(guestServerRepository, raidConfigurationResolutionProvider,
                raidVolumeRepository, detailRepository, nicRepository,
                progressRepository, historyRepository, firmwareResolutionProvider, holdTtlPolicy, retryPolicy,
                new FlashTimeoutPolicy(new MockEnvironment()), settingLedger, observations, new ObjectMapper(),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.osinstall.OsInstallingExecutor.class),   // 계열 설치기 없음 = 카드 없음
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.osinstall.OsFamilyNameProvider.class),
                new OsInstallCardAssemblers(List.of()),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.engine.osinstall.ossetting.OsSettingLedger.class),
                java.time.Clock.systemDefaultZone(),
                new com.example.serverprovision.execution.engine.firmware.FlashProgressBoard(),
                stallBoard,
                contactBoard,
                new com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProviders(List.of(flashProvider)),
                org.mockito.Mockito.mock(com.example.serverprovision.execution.collection.service.BiosCollectionGuard.class));
        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(detailRepository.findByServerIdWithBoardModel(server.getId())).willReturn(Optional.empty());
        given(nicRepository.findAllByServerIdOrderByPrimary(server.getId())).willReturn(List.of());
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.empty());
    }

    /** BMC 주소가 있는 상세를 돌려주게 한다. 굽기 수단이 이 서버를 지원하게 된다. 보드 시리얼은 null 이면 비워 둔다. */
    private void bmcDetail(String boardSerial) {
        given(detailRepository.findByServerIdWithBoardModel(any())).willReturn(Optional.of(
                com.example.serverprovision.execution.entity.GuestServerDetail.builder()
                        .boardModel(org.mockito.Mockito.mock(com.example.serverprovision.management.board.entity.BoardModel.class))
                        .bmcIp(com.example.serverprovision.execution.vo.IpAddressVO.of("10.10.0.51"))
                        .boardSerial(boardSerial).build()));
    }

    private GuestServerDetailResponse detailWith(ProvisioningProgress progress, List<ProvisioningHistory> rows) {
        given(progressRepository.findByGuestServer_Id(server.getId())).willReturn(Optional.of(progress));
        given(historyRepository.findAllByServerIdOrderByStartedAt(server.getId())).willReturn(rows);
        return service.findDetail(server.getId());
    }

    /** 커서를 빌더에서 직접 놓는다 — {@code positionAt} 은 phase 이탈을 막는 가드가 있다(교차는 advanceToEntry 전용). */
    private ProvisioningProgress progressAt(ProvisioningPhaseStep step, LocalDateTime start) {
        ProvisioningProgress p = ProvisioningProgress.builder()
                .id(UUID.randomUUID()).guestServer(server)
                .currentStep(step)
                .lastTransitionAt(start).build();
        p.start(start);
        return p;
    }

    /** 굽기에 착수한 서버. 워커가 전원을 끄며 커서를 놓은 뒤의 상태다. 착수 전의 서버는 {@link #progressAt} 그대로다. */
    private ProvisioningProgress flashingAt(ProvisioningPhaseStep step, LocalDateTime start) {
        ProvisioningProgress p = progressAt(step, start);
        p.positionAt(step, start);
        return p;
    }

    private ProvisioningHistory closedAxis(ProvisioningPhaseStep step, String name, String version, LocalDateTime at) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, step, at.minusMinutes(1),
                ProvisioningHistory.flashTargetMeta(name, version, 1L, "/task/1"));
        row.closeFlash(ProvisioningStatus.SUCCEEDED, FlashLedger.FLASH_COMPLETED, "전송 완료", at);
        return row;
    }

    private ProvisioningHistory powerEvent(ProvisioningPhaseStep step, String reason, String detail, LocalDateTime at) {
        return ProvisioningHistory.instant(server, step, ProvisioningStatus.SUCCEEDED,
                ProvisioningHistory.flashOutcomeMeta(reason, detail), at);
    }

    @Test
    @DisplayName("진리표 1행: 열린 굽기 기록에 작업 경로가 없으면 굽는 중이라고 말하지 않는다. 굽기 시작을 확인하는 중이다")
    void stageRow1_unsettledRequestIsNotCalledFlashing() {
        ProvisioningHistory unsettled = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING,
                now.minusMinutes(5), ProvisioningHistory.flashTargetMeta("BIOS 표준", "F29", 1L, null));

        GuestServerDetailResponse detail = detailWith(
                flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(6)), List.of(unsettled));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BIOS 굽기 시작을 확인하는 중");
        // 남은 시간은 굽기 시한까지다. 확인되지 않으면 그때까지 잠긴다.
        assertThat(minutesLeft(detail)).isBetween(9L, 10L);
        // 개요의 국면 한 줄에도 이 문구만 나간다. 앞에 '굽는 중' 이 붙으면 굽는지 모른다는 말과 어긋난다.
        assertThat(detail.currentStageText()).startsWith("BIOS 굽기 시작을 확인하는 중").doesNotContain("굽는 중");
    }

    @Test
    @DisplayName("진리표 1행 — 열린 굽기가 있으면 '{축} 굽는 중' + 기점은 그 행 startedAt(엔진과 같은 시계)")
    void stageRow1_running() {
        ProvisioningHistory running = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING,
                now.minusMinutes(5), ProvisioningHistory.flashTargetMeta("BIOS 표준", "F29", 1L, "/task/1"));

        GuestServerDetailResponse detail = detailWith(
                flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(6)), List.of(running));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BIOS 굽는 중");
        // BIOS 기본 시한 15분 · 5분 경과 — 기점이 행 startedAt 이라야 이 범위다(lastTransitionAt 이면 달라진다).
        assertThat(minutesLeft(detail)).isBetween(9L, 10L);
        assertThat(detail.firmwareFlash().axes())
                .anySatisfy(axis -> assertThat(axis.targetVersion()).isEqualTo("BIOS 표준 (F29)"));   // R7
        // 이 단계가 진행 중일 때는 개요의 국면 한 줄이 이 카드의 문구를 쓴다. 진행 중 판정을 지나치게 좁히면 여기서 걸린다.
        assertThat(detail.firmwareFlash().running()).isTrue();
        assertThat(detail.currentStageText()).startsWith("BIOS 굽는 중");
    }

    @Test
    @DisplayName("진리표 1b행 — 한 축만 닫히고 다음 축이 아직이면 'BMC 굽기를 곧 시작합니다'")
    void stageRow1b_gapBetweenAxes() {
        planned(selected("F29"), selected("13.06.27"));
        GuestServerDetailResponse detail = detailWith(
                flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(10)),
                List.of(closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(2))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BMC 굽기를 곧 시작합니다");
        assertThat(detail.firmwareFlash().timedWait()).isNull();
    }

    @Test
    @DisplayName("진리표 2 · 3행 — 축 전부 닫힘 뒤 전원 사건 행 유무가 '투입 대기' 와 '복귀 대기(기점 = 사건 행)' 를 가른다")
    void stageRow2And3_powerEventSwitches() {
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(30));
        List<ProvisioningHistory> closed = List.of(
                closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(18)),
                closedAxis(ProvisioningPhaseStep.BMC_UPDATING, "BMC 표준", "13.06.27", now.minusMinutes(18)));

        assertThat(detailWith(progress, closed).firmwareFlash().stageText())
                .isEqualTo("전원을 곧 켭니다");   // 2행

        List<ProvisioningHistory> withPowerOn = List.of(closed.get(0), closed.get(1),
                powerEvent(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.POWER_ON,
                        "다음 부팅 PXE 강제 : 반영 확인 · 전원이 켜졌습니다", now.minusMinutes(5)));
        GuestServerDetailResponse detail = detailWith(progress, withPowerOn);
        assertThat(detail.firmwareFlash().stageText()).isEqualTo("전원을 켜고 서버 복귀를 기다리는 중");   // 3행
        // 복귀 시한 20분 · 기점 = 전원 사건 행(5분 전) — 축 종료(18분 전)가 기점이면 2분 이하로 떨어진다.
        assertThat(minutesLeft(detail)).isBetween(14L, 15L);
    }

    @Test
    @DisplayName("진리표 4행 — 전원 투입 뒤 접촉이 살아나면 '반영 확인 대기'")
    void stageRow4_guestReturned() {
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(30));
        server.touchSeen(now.minusMinutes(1));

        GuestServerDetailResponse detail = detailWith(progress, List.of(
                closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(18)),
                closedAxis(ProvisioningPhaseStep.BMC_UPDATING, "BMC 표준", "13.06.27", now.minusMinutes(18)),
                powerEvent(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.POWER_ON, "전원 투입", now.minusMinutes(5))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("버전을 곧 확인합니다");
    }

    @Test
    @DisplayName("진리표 5행 — 커서가 phase 를 떠났으면 '반영 확인 완료 · 전진'(카드는 완료 요약 유지)")
    void stageRow5_advanced() {
        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(30)),
                List.of(closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(18))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("반영 확인 완료");
    }

    @Test
    @DisplayName("사유 열(R5) — 실패 행의 detail 이 steps.note 로 나온다 · 하트비트는 최신 관측을 싣는다")
    void noteAndHeartbeat() {
        observations.note(server.getId(), "BMC Task 확인 — 굽는 중", now.minusSeconds(10));
        ProvisioningHistory failed = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(FlashLedger.VERIFY_MISMATCH, "목표 F29 · 확인 F27"), now);

        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(5)), List.of(failed));

        assertThat(detail.steps()).anySatisfy(step -> assertThat(step.note()).isEqualTo("구운 뒤 다시 읽은 버전이 목표와 다릅니다(목표 F29, 읽은 값 F27)."));
        assertThat(detail.firmwareFlash()).isNotNull();
        assertThat(detail.firmwareFlash().lastObservation()).endsWith("BMC Task 확인 — 굽는 중");
    }

    @Test
    @DisplayName("설정 축 국면 — 재부팅 뒤 접촉이 살아나면 'readback 대기', 원장 meta 가 유일한 재료다")
    void settingAxisReadbackStage() {
        ProvisioningHistory row = settingLedger.open(server, new BiosSettingTarget(Map.of("A", "B")), now.minusMinutes(3));
        settingLedger.markRebooted(row, now.minusMinutes(2));
        server.touchSeen(now.minusMinutes(1));

        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(4)), List.of(row));

        assertThat(detail.firmwareSetting()).isNotNull();
        assertThat(detail.firmwareSetting().axes())
                .anySatisfy(axis -> {
                    assertThat(axis.label()).isEqualTo("BIOS");
                    assertThat(axis.stageText()).isEqualTo("재부팅 뒤 설정 값을 확인하는 중");
                });
        assertThat(detail.firmwareSetting().waitingReason()).isNull();   // 열린 행이 있으니 침묵 대기가 아니다
    }

    @Test
    @DisplayName("설정 축의 복귀 대기는 굽기 구간처럼 남은 시간에 시한 시각을 붙이고, 시한이 지나면 남은 시간을 싣지 않는다(HF69)")
    void settingAxisReturnWaitCarriesDeadlineClock() {
        java.time.Duration limit = new FlashTimeoutPolicy(new org.springframework.mock.env.MockEnvironment()).returnLimit();
        ProvisioningHistory waiting = settingLedger.open(server, new BiosSettingTarget(Map.of("A", "B")), now.minusMinutes(3));
        settingLedger.markRebooted(waiting, now.minusMinutes(2));

        GuestServerDetailResponse.AxisSetting bios = biosAxisOf(detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(4)), List.of(waiting)));

        assertThat(bios.stageText()).isEqualTo("재부팅 뒤 서버 복귀를 기다리는 중");
        assertThat(bios.stageRemainingText())
                .isEqualTo(com.example.serverprovision.global.util.RemainingTimeText.until(now.minusMinutes(2).plus(limit), now));

        ProvisioningHistory expired = settingLedger.open(server, new BiosSettingTarget(Map.of("A", "B")),
                now.minus(limit).minusMinutes(3));
        settingLedger.markRebooted(expired, now.minus(limit).minusMinutes(1));

        GuestServerDetailResponse.AxisSetting over = biosAxisOf(detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minus(limit).minusMinutes(4)), List.of(expired)));

        assertThat(over.stageText()).isEqualTo("재부팅 뒤 서버 복귀를 기다리는 중");
        assertThat(over.stageRemainingText()).isNull();
    }

    private static GuestServerDetailResponse.AxisSetting biosAxisOf(GuestServerDetailResponse detail) {
        return detail.firmwareSetting().axes().stream().filter(axis -> axis.label().equals("BIOS")).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("대기 사유(R6) — 커서가 설정 축인데 열린 행이 없으면 침묵 사유 + 시리얼 부재 힌트")
    void settingWaitingReasonWithSerialHint() {
        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BMC_SETTING, now.minusMinutes(2)), List.of());

        assertThat(detail.firmwareSetting()).isNotNull();
        assertThat(detail.firmwareSetting().waitingReason())
                .contains("BMC 신원을 확인하는 중")
                .contains("보드 시리얼이 없어");   // detail 미적재 게스트 — E3-3 O-1 의 재연
    }

    @Test
    @DisplayName("HF71 회수한 서버의 설정 판은 신원 확인도 시한도 말하지 않는다. 회수가 닫은 기록이 있어도 같다")
    void decommissionedDuringSetting_showsNoWait() {
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BMC_SETTING, now.minusMinutes(2));
        ProvisioningHistory closed = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_SETTING, now.minusMinutes(1),
                "{\"origin\":\"setting\",\"axis\":\"BMC\",\"items\":{}}");
        closed.closeHalted("서버 회수", now);
        server.decommission(now);
        progress.stopMotion();

        assertThat(detailWith(progress, List.of()).firmwareSetting().waitingReason()).isNull();
        assertThat(detailWith(progress, List.of(closed)).firmwareSetting().waitingReason()).isNull();
    }

    @Test
    @DisplayName("HF71 굽기를 시작하기 전에 회수한 서버는 운동 표시가 비어도 다음 굽기를 예고하지 않는다")
    void decommissionedBeforeFlash_saysNothingNext() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));
        List<ProvisioningHistory> entered = List.of(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.PHASE_ENTERED,
                "단계를 시작했습니다.", now.minusMinutes(1)));
        server.decommission(now);
        progress.stopMotion();

        assertThat(detailWith(progress, List.of()).firmwareFlash().stageText()).isNull();
        assertThat(detailWith(progress, entered).firmwareFlash().stageText()).isNull();
        assertThat(detailWith(progress, entered).firmwareFlash().running()).isFalse();
    }

    @Test
    @DisplayName("목록 연결 표지의 재료: 요약은 '침묵이 설계인 구간' 판정을 그대로 나른다. 착수 전에도 참이고 조작을 막는 판정과는 다르다")
    void summaryCarriesGuestSilenceExpected() {
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(5));
        given(guestServerRepository.findAllByOrderByCreatedAtDesc()).willReturn(List.of(server));
        given(detailRepository.findAllByServerIdInWithBoardModel(any())).willReturn(List.of());
        given(nicRepository.findPrimaryByServerIdIn(any())).willReturn(List.of());
        given(progressRepository.findAllByGuestServer_IdIn(any())).willReturn(List.of(progress));

        List<GuestServerSummaryResponse> rows = service.findAll();

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().guestSilence()).isEqualTo(com.example.serverprovision.execution.enums.GuestSilence.WORKER_DRIVING);
        assertThat(progress.isDisruptionBlocked()).isFalse();   // 착수 전이라 수동 실패 전환과 회수는 열려 있다
    }

    @Test
    @DisplayName("침묵 대기 카드(CP5 F-2) — 원장 행 0 이어도 커서가 펌웨어 축이면 카드, 신원 확인 문구, 첫 접촉 한도가 그려진다")
    void flashWaitingCardWhenNoRows() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail(null);
        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2)), List.of());

        assertThat(detail.firmwareFlash()).isNotNull();
        assertThat(detail.firmwareFlash().axes()).hasSize(2);
        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BMC 신원을 확인하는 중");
        // 첫 접촉 한도는 굽기 시한(15분)이 아니라 5분이다. 2분이 지났으니 3분 안쪽이 남는다.
        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT);
        assertThat(minutesLeft(detail)).isBetween(2L, 3L);
        assertThat(detail.firmwareFlash().identitySerialMissing()).isTrue();   // 상세와 BMC 주소는 있고 보드 시리얼만 없다
    }

    @Test
    @DisplayName("착수 전인데 굽기 계획이 막힌 서버 — 워커가 BMC 를 부르지 않으므로 첫 접촉 한도와 접촉 상황을 내지 않는다")
    void blockedBeforeStartShowsNoContactWait() {
        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2)), List.of());

        assertThat(detail.firmwareFlash().timedWait()).isNull();
        assertThat(detail.firmwareFlash().bmcContact()).isNull();
        assertThat(detail.firmwareFlash().identitySerialMissing()).isFalse();
    }

    @Test
    @DisplayName("결손 대기 중의 침묵 카드 — 신원 확인과 굽기 시한이 아니라 자원 대기와 그 시한을 말한다")
    void flashWaitingCardWhileHolding() {
        ProvisioningProgress holding = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2));
        holding.holdForShortage(now.minusMinutes(1));

        GuestServerDetailResponse detail = detailWith(holding, List.of());

        assertThat(detail.firmwareFlash()).isNotNull();
        assertThat(detail.firmwareFlash().stageText())
                .isEqualTo("자원이 갖춰지기를 기다리는 중")
                .doesNotContain("신원");                                   // 대기 중에는 워커가 BMC 를 부르지 않는다
        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.RESOURCE_SHORTAGE);
        assertThat(detail.firmwareFlash().bmcContact()).isNull();
    }

    @Test
    @DisplayName("꺼짐 경고 — 대기 시한 만료로 실패한 서버는 굽기를 시작하지 않았으므로 꺼져 있다고 하지 않는다")
    void holdTtlFailureIsNotPoweredOff() {
        ProvisioningProgress expired = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2));
        expired.holdForShortage(now.minusMinutes(1));
        expired.markFailed(now);
        ProvisioningHistory ttlRow = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta("BIOS=MARKER_MISSING BMC=13.06.27", java.time.Duration.ofHours(48)), now);

        assertThat(detailWith(expired, List.of(ttlRow)).firmwareFlash().poweredOff()).isFalse();
    }

    @Test
    @DisplayName("집행 줄 — 대기 시한 만료의 실패는 BIOS 굽기의 결과가 아니다. 두 줄 모두 대기로 남는다")
    void holdTtlFailureIsNotAnAxisResult() {
        ProvisioningProgress expired = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2));
        expired.holdForShortage(now.minusMinutes(1));
        expired.markFailed(now);
        ProvisioningHistory ttlRow = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta("BIOS=BIOS_SETTING_BLOCKED BMC=13.06.27", java.time.Duration.ofHours(48)), now);

        GuestServerDetailResponse detail = detailWith(expired, List.of(ttlRow));

        assertThat(detail.firmwareFlash().axes()).extracting(GuestServerDetailResponse.AxisFlash::state)
                .containsExactly(AxisFlashState.PENDING, AxisFlashState.PENDING);
        assertThat(detail.steps()).extracting(GuestServerDetailResponse.Step::note)
                .containsExactly("자원 대기 시한(48시간)이 지나 실패했습니다. 자원을 되살린 뒤 재시도해야 합니다.");
    }

    @Test
    @DisplayName("꺼짐 경고 — 굽다 멈춘 실패는 종전대로 꺼져 있다고 알린다")
    void flashFailureIsPoweredOff() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        failed.markFailed(now);

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(failed, List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(18)),
                failedFlash(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.FLASH_TIMEOUT, now))).firmwareFlash();

        assertThat(flash.poweredOff()).isTrue();
        // 이 단계에서 실패한 서버는 진행 중도 아니고 지나간 것도 아니다. 구간 문구는 비우고 실패 표시에 맡긴다.
        assertThat(flash.stageText()).isNull();
        assertThat(flash.running()).isFalse();
    }

    @Test
    @DisplayName("꺼짐 경고: 전원을 켠 뒤 반영 확인에서 실패한 서버는 켜져 있으므로 꺼져 있다고 하지 않는다. 집행 줄에는 구운 펌웨어의 이름과 버전이 보인다")
    void verifyMismatchAfterPowerOnIsNotPoweredOff() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(30));
        server.touchBoot(now.minusMinutes(1));
        failed.markFailed(now);
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.add(failure(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.VERIFY_MISMATCH, now));

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(failed, rows).firmwareFlash();

        assertThat(flash.poweredOff()).isFalse();
        assertThat(flash.axes()).first().satisfies(bios -> {
            assertThat(bios.state()).isEqualTo(com.example.serverprovision.execution.engine.firmware.AxisFlashState.FAILED);
            assertThat(bios.targetVersion()).isEqualTo("BIOS 표준 (F29)");
        });
    }

    @Test
    @DisplayName("꺼짐 경고: 전원을 끄기 전에 실패한 서버는 끈 적이 없으므로 꺼져 있다고 하지 않는다")
    void failureBeforePowerOffIsNotPoweredOff() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        failed.markFailed(now);

        assertThat(detailWith(failed, List.of(failure(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.BMC_UNREACHABLE, now)))
                .firmwareFlash().poweredOff()).isFalse();
    }

    @Test
    @DisplayName("꺼짐 경고: 전원을 끈 뒤 서버가 부팅해 왔으면 누가 켠 것이므로 꺼져 있다고 하지 않는다")
    void bootAfterPowerOffIsNotPoweredOff() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        failed.markFailed(now.minusMinutes(5));
        server.touchBoot(now.minusMinutes(1));

        assertThat(detailWith(failed, List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(18)),
                failedFlash(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.FLASH_TIMEOUT, now.minusMinutes(5))))
                .firmwareFlash().poweredOff()).isFalse();
    }

    @ParameterizedTest(name = "기록을 넣은 뒤 {0} 초에 도착한 부팅은 복귀가 아니다")
    @ValueSource(ints = {-2, 0})
    @DisplayName("꺼짐 경고: 부팅 도착은 전원 차단 기록을 넣은 시각과 견준다. 그 시각이나 그 전의 부팅은 끄기 전의 것이다")
    void bootNotAfterTheSwitchOffIsNotAReturn(int secondsAfterTheRecord) {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        failed.markFailed(now);
        ProvisioningHistory off = powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(18));
        LocalDateTime written = now.minusMinutes(18).plusSeconds(4);
        org.springframework.test.util.ReflectionTestUtils.setField(off, "createdAt", written);
        server.touchBoot(written.plusSeconds(secondsAfterTheRecord));

        assertThat(detailWith(failed, List.of(off, failedFlash(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.FLASH_TIMEOUT, now)))
                .firmwareFlash().poweredOff()).isTrue();
    }

    @Test
    @DisplayName("꺼짐 경고: 전원을 끈 뒤의 주기 접촉은 복귀가 아니다. 진단 환경은 전원이 끊기기 직전에도 접촉한다")
    void checkinAfterPowerOffIsNotAReturn() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        failed.markFailed(now);
        server.touchBoot(now.minusMinutes(19));
        server.touchSeen(now.minusMinutes(17));

        assertThat(detailWith(failed, List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(18)),
                failedFlash(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.FLASH_TIMEOUT, now))).firmwareFlash().poweredOff()).isTrue();
    }

    @Test
    @DisplayName("꺼짐 경고: 복귀 시한 만료는 전원을 켜려 한 뒤의 실패라 꺼져 있다고 하지 않는다")
    void returnTimeoutIsNotPoweredOff() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(60));
        failed.markFailed(now);
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.removeLast();   // 전원 투입을 확인하지 못해 기록이 없는 경우까지 덮는다
        rows.add(failure(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.RETURN_TIMEOUT, now));

        assertThat(detailWith(failed, rows).firmwareFlash().poweredOff()).isFalse();
    }

    @Test
    @DisplayName("꺼짐 경고: 복귀 시한 만료로 실패했다가 재시도한 서버가 전원을 다시 끈 뒤 실패하면 꺼져 있다고 알린다. 앞 시도의 기록에 가려지지 않는다")
    void failureAfterRetryIsJudgedByTheLatestPowerRecord() {
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(90));
        failed.markFailed(now);
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.add(failure(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.RETURN_TIMEOUT, now.minusMinutes(10)));
        rows.add(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(2)));
        rows.add(failure(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.IDENTITY_MISMATCH, now));

        assertThat(detailWith(failed, rows).firmwareFlash().poweredOff()).isTrue();
    }

    @Test
    @DisplayName("구간 문구: 전원을 끈 직후에는 다음에 구울 펌웨어의 이름을 쓴다. BIOS 를 구울 서버는 'BIOS 굽기를 곧 시작합니다' 다")
    void gapBeforeTheFirstFlashNamesTheFirmwareToFlash() {
        planned(selected("F29"), selected("13.06.27"));

        GuestServerDetailResponse detail = detailWith(flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1)),
                List.of(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusSeconds(20))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BIOS 굽기를 곧 시작합니다");
    }

    @Test
    @DisplayName("구간 문구: BIOS 를 건너뛰는 서버는 전원을 끈 직후에도 'BMC 굽기를 곧 시작합니다' 다")
    void gapBeforeTheFirstFlashSkipsOverUnselectedFirmware() {
        planned(AxisResolution.of(com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.NO_CANDIDATE),
                selected("13.06.27"));

        GuestServerDetailResponse detail = detailWith(flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1)),
                List.of(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusSeconds(20))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BMC 굽기를 곧 시작합니다");
    }

    @Test
    @DisplayName("구간 문구: 남은 펌웨어가 모두 건너뛸 것이면 다음 일은 전원 투입이므로 '전원을 곧 켭니다' 다")
    void gapWithNothingLeftToFlashSaysPowerOnSoon() {
        planned(AxisResolution.of(com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.NO_CANDIDATE),
                AxisResolution.of(com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.NO_CANDIDATE));

        GuestServerDetailResponse detail = detailWith(flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1)),
                List.of(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusSeconds(20))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("전원을 곧 켭니다");
    }

    @Test
    @DisplayName("구간 문구: 앞 시도의 기록이 남은 채 다시 자원 대기에 들어간 서버는 굽기 문구가 아니라 대기 문구다")
    void holdingAgainAfterAnEarlierAttemptSaysWaiting() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress holding = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2));
        holding.holdForShortage(now.minusMinutes(1));
        ProvisioningHistory earlier = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED,
                ProvisioningHistory.holdTtlMeta("BIOS=MARKER_MISSING BMC=13.06.27", java.time.Duration.ofHours(48)), now.minusHours(1));

        GuestServerDetailResponse detail = detailWith(holding, List.of(earlier));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("자원이 갖춰지기를 기다리는 중");
        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.RESOURCE_SHORTAGE);
    }

    @Test
    @DisplayName("구간 문구: 굽기 계획이 없는 서버는 남은 것을 모두 건너뛰므로 '전원을 곧 켭니다' 다")
    void gapWithoutAnyPlanSaysPowerOnSoon() {
        GuestServerDetailResponse detail = detailWith(flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1)),
                List.of(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusSeconds(20))));

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("전원을 곧 켭니다");
    }

    @Test
    @DisplayName("구간 문구: 재시도해 착수 전으로 돌아간 서버는 앞 시도의 기록이 있어도 착수 전의 문구다")
    void retriedServerBeforeStartSpeaksLikeAFreshOne() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail("BOARD-SERIAL-1");
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.add(failure(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.RETURN_TIMEOUT, now.minusMinutes(10)));

        GuestServerDetailResponse detail = detailWith(progressAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(1)), rows);

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("BMC 신원을 확인하는 중");
        // 커서가 BMC 굽기에 있어도 착수 전의 한도는 그 펌웨어의 굽기 시한(30분)이 아니라 첫 접촉 한도다. 엔진도 같은 한도로 닫는다.
        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT);
        assertThat(minutesLeft(detail)).isBetween(3L, 4L);
    }

    @Test
    @DisplayName("구간 문구: 재시도한 서버가 전원을 다시 끈 뒤에는 앞 시도의 전원 투입 기록이 아니라 마지막 전원 기록을 본다")
    void retriedServerAfterPowerOffLooksAtTheLatestPowerRecord() {
        planned(selected("F29"), selected("13.06.27"));
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.add(failure(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.RETURN_TIMEOUT, now.minusMinutes(10)));
        rows.add(powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusSeconds(15)));

        GuestServerDetailResponse detail = detailWith(flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusSeconds(15)), rows);

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("전원을 곧 켭니다");
    }

    @Test
    @DisplayName("진행 정지: 워커가 이 서버를 연달아 처리하지 못하면 처음 실패한 때와 함께 싣는다. 한두 번의 실패는 싣지 않는다")
    void stallIsReportedOnceItPersists() {
        ProvisioningProgress flashing = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(5));
        List<ProvisioningHistory> rows = List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(5)));
        LocalDateTime firstFailure = now.minusSeconds(30);

        stallBoard.failed(flashing, firstFailure);
        stallBoard.failed(flashing, now.minusSeconds(20));
        assertThat(detailWith(flashing, rows).stall()).isNull();

        stallBoard.failed(flashing, now.minusSeconds(10));
        assertThat(detailWith(flashing, rows).stall()).isEqualTo(new GuestServerDetailResponse.Stall(firstFailure));

        stallBoard.recovered(server.getId());
        assertThat(detailWith(flashing, rows).stall()).isNull();
    }

    @Test
    @DisplayName("진행 정지: 재시도한 서버는 앞 시도의 실패를 이어 세지 않는다. 재시도 뒤 세 번째 실패부터 그 시도의 시각으로 싣는다")
    void stallStartsOverAfterARetry() {
        ProvisioningProgress flashing = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(30));
        failThrice(flashing, now.minusMinutes(20));
        assertThat(detailWith(flashing, List.of()).stall()).isNotNull();

        // 워커 밖에서 실패가 기록되고 운영자가 재시도했다. 워커는 그 사이 이 서버를 끝까지 돌린 적이 없어 게시판의 기록이 남아 있다.
        flashing.markFailed(now.minusMinutes(10));
        flashing.clearFailed(now.minusMinutes(5));
        assertThat(detailWith(flashing, List.of()).stall()).isNull();

        LocalDateTime firstAfterRetry = now.minusMinutes(4);
        stallBoard.failed(flashing, firstAfterRetry);
        assertThat(detailWith(flashing, List.of()).stall()).isNull();   // 재시도 뒤 한 번의 실패로는 알리지 않는다
        stallBoard.failed(flashing, now.minusMinutes(3));
        stallBoard.failed(flashing, now.minusMinutes(2));
        assertThat(detailWith(flashing, List.of()).stall())
                .isEqualTo(new GuestServerDetailResponse.Stall(firstAfterRetry));
    }

    @Test
    @DisplayName("진행 정지: 실패로 끝난 서버에는 싣지 않는다. 실패 처리와 같은 때에 돌던 주기의 실패가 그 뒤에 적혀도 같다")
    void stallIsNotReportedForAFailedServer() {
        ProvisioningProgress failed = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(10));
        failed.markFailed(now.minusMinutes(1));
        failThrice(failed, now.minusSeconds(50));

        assertThat(detailWith(failed, List.of()).stall()).isNull();
    }

    @Test
    @DisplayName("진행 정지: 완주한 서버에는 싣지 않는다")
    void stallIsNotReportedForACompletedServer() {
        ProvisioningProgress completed = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(10));
        completed.markCompleted(now.minusMinutes(1));
        failThrice(completed, now.minusSeconds(50));

        assertThat(detailWith(completed, List.of()).stall()).isNull();
    }

    @Test
    @DisplayName("진행 정지: 회수한 서버에는 싣지 않는다. 회수는 진행 행을 바꾸지 않아 게시판의 기록이 그 진행의 것으로 남는다")
    void stallIsNotReportedForADecommissionedServer() {
        ProvisioningProgress flashing = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(10));
        failThrice(flashing, now.minusMinutes(2));
        assertThat(detailWith(flashing, List.of()).stall()).isNotNull();

        server.decommission(now);

        assertThat(detailWith(flashing, List.of()).stall()).isNull();
    }

    /** 그 진행에서 워커의 주기가 10 초 간격으로 세 번 실패했다고 게시판에 적는다. 알릴 만큼이 되는 횟수다. */
    private void failThrice(ProvisioningProgress progress, LocalDateTime first) {
        for (int i = 0; i < 3; i++) {
            stallBoard.failed(progress, first.plusSeconds(10L * i));
        }
    }

    /** 굽기 계획을 준다. 주지 않으면 구울 펌웨어가 정해지지 않은 서버다. */
    private void planned(AxisResolution bios, AxisResolution bmc) {
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.of(
                new com.example.serverprovision.execution.engine.firmware.FirmwareResolution(bios, bmc)));
    }

    private static AxisResolution selected(String version) {
        return AxisResolution.selected(1L, version, "/opt/fw/" + version + "/image.bin");
    }

    /** 사유만 든 실패 기록. 신원 확인 실패, 반영 확인 실패, 복귀 시한 만료가 이렇게 남는다. */
    private ProvisioningHistory failure(ProvisioningPhaseStep step, String reason, LocalDateTime at) {
        return ProvisioningHistory.instant(server, step, ProvisioningStatus.FAILED,
                ProvisioningHistory.flashOutcomeMeta(reason, "실패 사유"), at);
    }

    /** 굽다 실패로 닫힌 굽기 기록. 이름과 버전이 남는다. */
    private ProvisioningHistory failedFlash(ProvisioningPhaseStep step, String reason, LocalDateTime at) {
        ProvisioningHistory row = ProvisioningHistory.openRunning(server, step, at.minusMinutes(16),
                ProvisioningHistory.flashTargetMeta("BIOS 표준", "F29", 1L, "/task/1"));
        row.closeFlash(ProvisioningStatus.FAILED, reason, "펌웨어 업데이트가 실패했습니다.", at);
        return row;
    }

    /** 굽기를 마친 서버의 원장: 전원 차단, 두 펌웨어의 굽기 완료, 전원 투입. */
    private List<ProvisioningHistory> flashedAndPoweredOn() {
        return List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(25)),
                closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(20)),
                closedAxis(ProvisioningPhaseStep.BMC_UPDATING, "BMC 표준", "13.06.27", now.minusMinutes(18)),
                powerEvent(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.POWER_ON, "전원 투입", now.minusMinutes(15)));
    }

    @Test
    @DisplayName("뒤 단계에서 실패한 서버: 굽기는 끝났으므로 꺼져 있다고 하지 않고 구간 문구는 '반영 확인 완료' 다")
    void laterPhaseFailureIsNotAFlashFailure() {
        ProvisioningProgress failedLater = progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(30));
        failedLater.markFailed(now);

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(failedLater, flashedAndPoweredOn()).firmwareFlash();

        assertThat(flash.poweredOff()).isFalse();
        assertThat(flash.stageText()).isEqualTo("반영 확인 완료");
        assertThat(flash.running()).isFalse();
    }

    @Test
    @DisplayName("굽기 step 에 머문 채 완주한 서버: 확인을 기다린다고 하지 않고 '반영 확인 완료' 다")
    void completedRunRestingOnFlashStepIsVerified() {
        ProvisioningProgress completed = progressAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(30));
        server.touchSeen(now.minusMinutes(10));
        completed.markCompleted(now.minusMinutes(9));

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(completed, flashedAndPoweredOn()).firmwareFlash();

        assertThat(flash.stageText()).isEqualTo("반영 확인 완료");
        assertThat(flash.running()).isFalse();
        assertThat(flash.poweredOff()).isFalse();
    }

    @Test
    @DisplayName("뒤 단계가 진행 중인 서버: 굽기 카드는 진행 중이 아니고 국면 한 줄이 굽기 카드의 문구를 쓰지 않는다")
    void laterPhaseRunningDoesNotBorrowTheFlashStage() {
        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(30)), flashedAndPoweredOn());

        assertThat(detail.firmwareFlash().running()).isFalse();
        assertThat(detail.firmwareFlash().stageText()).isEqualTo("반영 확인 완료");
        assertThat(detail.currentStageText()).isNull();
    }

    @Test
    @DisplayName("뒤 단계가 일하는 중인 서버: 국면 한 줄은 그 단계의 문구다")
    void laterPhaseWorkingSpeaksForItself() {
        ProvisioningHistory settingRow = settingLedger.open(server, new BiosSettingTarget(Map.of("A", "B")), now.minusMinutes(3));
        settingLedger.markRebooted(settingRow, now.minusMinutes(2));
        server.touchSeen(now.minusMinutes(1));
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());
        rows.add(settingRow);

        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_SETTING, now.minusMinutes(30)), rows);

        assertThat(detail.firmwareFlash().running()).isFalse();
        assertThat(detail.currentStageText()).isEqualTo("BIOS 재부팅 뒤 설정 값을 확인하는 중");
    }

    @Test
    @DisplayName("착수한 뒤 건너뛸 수 없는 BIOS 를 구울 수 없게 된 실패 — BIOS 줄이 실패와 그 문장을 보이고, 전원을 끈 뒤라 꺼져 있다고 알린다")
    void resolveBlockedFailureShowsSentenceAndPoweredOff() {
        String sentence = "BIOS: BIOS 설정에 앞서 구울 BIOS 펌웨어를 쓸 수 없습니다. 펌웨어 파일을 찾을 수 없습니다.";
        ProvisioningProgress failed = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(5));
        failed.markFailed(now);
        ProvisioningHistory powerOff = powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF,
                "전원 차단(ForceOff) — 굽는 동안 꺼진 채 유지됩니다", now.minusMinutes(1));
        ProvisioningHistory blocked = ProvisioningHistory.instant(server, ProvisioningPhaseStep.BIOS_UPDATING,
                ProvisioningStatus.FAILED, ProvisioningHistory.flashOutcomeMeta(FlashLedger.RESOLVE_BLOCKED, sentence), now);

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(failed, List.of(powerOff, blocked)).firmwareFlash();

        assertThat(flash.poweredOff()).isTrue();
        assertThat(flash.axes().get(0).state()).isEqualTo(AxisFlashState.FAILED);
        assertThat(flash.axes().get(0).detail()).isEqualTo(sentence);
        assertThat(flash.axes().get(1).state()).isEqualTo(AxisFlashState.PENDING);   // BMC 는 손대지 않았다
    }

    @Test
    @DisplayName("갱신 계획 — BIOS 설정이 걸린 차단이면 BIOS 줄이 그 문장을 보이고, 대기 중이면 남은 시간을 함께 싣는다")
    void firmwarePlanShowsBiosSettingBlockSentence() {
        String sentence = "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F47)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";
        given(firmwareResolutionProvider.resolveFor(server.getId())).willReturn(Optional.of(new FirmwareResolution(
                AxisResolution.of(FirmwareAxisReason.BIOS_SETTING_BLOCKED, sentence),
                AxisResolution.selected(2L, "13.06.27", "/firmware/bmc/image.ima_enc"))));
        given(holdTtlPolicy.remainingMinutes(any(), any())).willReturn(2879L);
        ProvisioningProgress holding = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2));
        holding.holdForShortage(now.minusMinutes(1));

        GuestServerDetailResponse.FirmwarePlan plan = detailWith(holding, List.of()).firmwarePlan();

        assertThat(plan.grade()).isEqualTo(ReadinessGrade.BLOCKED);
        assertThat(plan.holding()).isTrue();
        assertThat(plan.holdRemainingMinutes()).isEqualTo(2879L);
        assertThat(plan.bios().selected()).isFalse();
        assertThat(plan.bios().message()).isEqualTo("BIOS: " + sentence);
        assertThat(plan.bmc().message()).isEqualTo("BMC 13.06.27 적용 예정");
    }

    @Test
    @DisplayName("HF70 갱신 계획: 이미 구운 BIOS 의 줄은 지금 막힌 사유가 아니라 구운 사실을 말한다. 남은 BMC 의 줄은 그대로다")
    void firmwarePlanSaysFlashedForTheSettledBios() {
        planned(AxisResolution.of(FirmwareAxisReason.NOT_APPROVED), selected("13.06.27"));
        List<ProvisioningHistory> rows = List.of(closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(20)));

        GuestServerDetailResponse.FirmwarePlan plan =
                detailWith(progressAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(1)), rows).firmwarePlan();

        assertThat(plan.bios().selected()).isTrue();
        assertThat(plan.bios().message()).isEqualTo("BIOS BIOS 표준 (F29) 굽기 완료");
        assertThat(plan.bmc().message()).isEqualTo("BMC 13.06.27 적용 예정");
    }

    // ==== HF48-1 — 시한이 있는 대기와 BMC 접촉 상황 ==============================

    private void unreached(ProvisioningProgress progress, int times, LocalDateTime first) {
        for (int i = 0; i < times; i++) {
            contactBoard.record(server.getId(), com.example.serverprovision.execution.engine.firmware.BmcContactEffect.UNREACHED,
                    progress.getLastTransitionAt(), first.plusSeconds(13L * i));
        }
    }

    @Test
    @DisplayName("HF48-1 첫 접촉: 워커가 아직 시도하지 않았으면 확인 전, 한두 번 실패하면 다시 시도 중, 세 번이면 경고다")
    void firstContact_statusFollowsTheBoard() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail("BOARD-SERIAL-1");
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));

        assertThat(detailWith(progress, List.of()).firmwareFlash().bmcContact().status())
                .isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.UNKNOWN);

        unreached(progress, 2, now.minusSeconds(50));
        GuestServerDetailResponse retrying = detailWith(progress, List.of());
        assertThat(retrying.firmwareFlash().bmcContact().status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING);
        assertThat(retrying.firmwareFlash().bmcContact().lost()).isTrue();
        assertThat(retrying.firmwareFlash().bmcContact().unreachableSince()).isEqualTo(now.minusSeconds(50));
        assertThat(retrying.firmwareFlash().bmcContact().lastReachedAt()).isNull();

        contactBoard.record(server.getId(), com.example.serverprovision.execution.engine.firmware.BmcContactEffect.UNREACHED,
                progress.getLastTransitionAt(), now.minusSeconds(20));
        GuestServerDetailResponse warning = detailWith(progress, List.of());
        assertThat(warning.firmwareFlash().bmcContact().warning()).isTrue();
        assertThat(warning.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT);
    }

    @Test
    @DisplayName("HF48-1 재시도 직후: 앞 시도에서 쌓인 접촉 실패는 지금 대기의 것이 아니라 확인 전이다")
    void retriedServer_doesNotShowTheOldWarning() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail("BOARD-SERIAL-1");
        ProvisioningProgress earlier = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(20));
        unreached(earlier, 30, now.minusMinutes(19));
        ProvisioningProgress retried = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusSeconds(5));

        GuestServerDetailResponse detail = detailWith(retried, List.of());

        assertThat(detail.firmwareFlash().bmcContact().status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.UNKNOWN);
        assertThat(detail.firmwareFlash().bmcContact().unreachableSince()).isNull();
    }

    @Test
    @DisplayName("HF48-1 굽는 중 연락이 끊기면 접촉이 다시 시도 중, 이어서 경고가 되고 마지막으로 닿은 시각이 남는다")
    void flashing_contactLostKeepsLastReached() {
        ProvisioningHistory running = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING,
                now.minusMinutes(5), ProvisioningHistory.flashTargetMeta("BIOS 표준", "F29", 1L, "/task/1"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(6));
        contactBoard.record(server.getId(), com.example.serverprovision.execution.engine.firmware.BmcContactEffect.REACHED,
                progress.getLastTransitionAt(), now.minusMinutes(2));
        unreached(progress, 3, now.minusSeconds(60));

        GuestServerDetailResponse detail = detailWith(progress, List.of(running));

        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.FLASHING);
        assertThat(detail.firmwareFlash().bmcContact().warning()).isTrue();
        assertThat(detail.firmwareFlash().bmcContact().lastReachedAt()).isEqualTo(now.minusMinutes(2));
    }

    @Test
    @DisplayName("HF48-1 BMC 를 굽는 동안의 침묵은 여유 시간 안에서 경고가 아니다")
    void bmcFlash_silenceWithinGraceIsNotAWarning() {
        ProvisioningHistory bmc = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING,
                now.minusMinutes(3), ProvisioningHistory.flashTargetMeta("BMC 표준", "13.06.27", 2L, "/task/2"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(4));
        unreached(progress, 5, now.minusSeconds(70));

        GuestServerDetailResponse detail = detailWith(progress, List.of(bmc));

        assertThat(detail.firmwareFlash().bmcContact().status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING);
    }

    @Test
    @DisplayName("HF59 BMC 굽기가 끝난 뒤 여유 안에서 닿지 않으면 재기동 중으로 넘긴다. 원장 줄과 같은 판정이다")
    void bmcFlash_silenceAfterTheFlashClosedIsRebooting() {
        ProvisioningHistory bmc = closedAxis(ProvisioningPhaseStep.BMC_UPDATING, "BMC 표준", "13.06.27", now.minusMinutes(2));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(4));
        unreached(progress, 5, now.minusSeconds(70));

        GuestServerDetailResponse.BmcContactView contact = detailWith(progress, List.of(bmc)).firmwareFlash().bmcContact();

        assertThat(contact.status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING);
        assertThat(contact.rebootingAfterFlash()).isTrue();
    }

    @Test
    @DisplayName("BMC 를 굽는 중(굽기 완료 판정 전)에 닿지 않으면 경고는 미루되 재기동 중이라고 하지 않는다. 화면은 단절 문장을 쓴다")
    void bmcFlash_silenceWhileFlashingIsNotRebooting() {
        ProvisioningHistory bmc = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING,
                now.minusMinutes(3), ProvisioningHistory.flashTargetMeta("BMC 표준", "13.06.27", 2L, "/task/2"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(4));
        unreached(progress, 5, now.minusSeconds(70));

        GuestServerDetailResponse.BmcContactView contact = detailWith(progress, List.of(bmc)).firmwareFlash().bmcContact();

        assertThat(contact.status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING);
        assertThat(contact.rebootingAfterFlash()).isFalse();
    }

    @Test
    @DisplayName("HF59 BMC 굽기 요청의 결과를 모르면(작업 경로 없음) 닿지 않아도 재기동이라고 하지 않는다")
    void bmcFlash_unsettledRequestSilenceIsNotRebooting() {
        ProvisioningHistory bmc = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING,
                now.minusMinutes(3), ProvisioningHistory.flashTargetMeta("BMC 표준", "13.06.27", 2L, null));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(4));
        unreached(progress, 2, now.minusSeconds(30));

        GuestServerDetailResponse.BmcContactView contact = detailWith(progress, List.of(bmc)).firmwareFlash().bmcContact();

        assertThat(contact.lost()).isTrue();
        assertThat(contact.rebootingAfterFlash()).isFalse();
    }

    @Test
    @DisplayName("HF59 재기동 여유가 지나 경고가 되면 재기동 중으로 넘기지 않는다. 화면은 단절 문장과 경고를 쓴다")
    void bmcFlash_silenceBeyondGraceIsNotRebooting() {
        ProvisioningHistory bmc = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BMC_UPDATING,
                now.minusMinutes(10), ProvisioningHistory.flashTargetMeta("BMC 표준", "13.06.27", 2L, "/task/2"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(11));
        unreached(progress, 3, now.minusMinutes(6));

        GuestServerDetailResponse.BmcContactView contact = detailWith(progress, List.of(bmc)).firmwareFlash().bmcContact();

        assertThat(contact.warning()).isTrue();
        assertThat(contact.rebootingAfterFlash()).isFalse();
    }

    @Test
    @DisplayName("HF59 BIOS 를 굽는 중의 단절은 BMC 재기동이 아니다")
    void biosFlash_silenceIsNotRebooting() {
        ProvisioningHistory bios = ProvisioningHistory.openRunning(server, ProvisioningPhaseStep.BIOS_UPDATING,
                now.minusMinutes(3), ProvisioningHistory.flashTargetMeta("BIOS 표준", "F29", 1L, "/task/1"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(4));
        unreached(progress, 2, now.minusSeconds(30));

        GuestServerDetailResponse.BmcContactView contact = detailWith(progress, List.of(bios)).firmwareFlash().bmcContact();

        assertThat(contact.status()).isEqualTo(com.example.serverprovision.execution.engine.firmware.BmcContactStatus.RETRYING);
        assertThat(contact.rebootingAfterFlash()).isFalse();
    }

    @Test
    @DisplayName("HF48-1 굽기 사이에 신원 확인이 닿지 못하면 그 대기의 시한을 낸다. 닿고 있으면 시한이 없다")
    void gapBetweenAxes_recontactWaitOnlyWhileLost() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(10));
        List<ProvisioningHistory> rows = List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(9)),
                closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(2)));

        GuestServerDetailResponse reached = detailWith(progress, rows);
        assertThat(reached.firmwareFlash().timedWait()).isNull();
        assertThat(reached.firmwareFlash().stageText()).isEqualTo("BMC 굽기를 곧 시작합니다");

        unreached(progress, 2, now.minusSeconds(40));
        GuestServerDetailResponse lost = detailWith(progress, rows);
        // 닿지 못하는 동안에는 다음 일의 예고가 아니라 지금 막힌 일을 말한다. 예고에 남은 시간이 붙으면 시작 예정 시각처럼 읽힌다.
        assertThat(lost.firmwareFlash().stageText()).isEqualTo("BMC 신원을 다시 확인하는 중");
        assertThat(lost.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_RECONTACT);
        // 다음에 구울 BMC 의 굽기 시한(30분)이 한도이고 기점은 마지막 전이(10분 전)다.
        assertThat(minutesLeft(lost)).isBetween(19L, 20L);
    }

    @Test
    @DisplayName("HF48-1 전원을 켠 뒤의 복귀 대기는 서버 복귀 대기의 시한을 내고, 개요의 한 줄에도 남은 시간이 붙는다")
    void serverReturn_waitAppearsInOverviewToo() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(26));

        GuestServerDetailResponse detail = detailWith(progress, flashedAndPoweredOn());

        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.SERVER_RETURN);
        assertThat(detail.currentStageText())
                .startsWith("전원을 켜고 서버 복귀를 기다리는 중, 남은 시간 ")
                .endsWith(" 까지)");
    }

    @Test
    @DisplayName("HF48-1 보드 시리얼이 있으면 시리얼 없음으로 알리지 않는다")
    void serialPresent_isNotFlaggedMissing() {
        planned(selected("F29"), selected("13.06.27"));
        com.example.serverprovision.execution.entity.GuestServerDetail withSerial =
                com.example.serverprovision.execution.entity.GuestServerDetail.builder()
                        .boardModel(org.mockito.Mockito.mock(com.example.serverprovision.management.board.entity.BoardModel.class))
                        .bmcIp(com.example.serverprovision.execution.vo.IpAddressVO.of("10.10.0.51"))
                        .boardSerial("BOARD-SERIAL-1").build();
        given(detailRepository.findByServerIdWithBoardModel(any())).willReturn(Optional.of(withSerial));

        GuestServerDetailResponse detail = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1)), List.of());

        assertThat(detail.firmwareFlash().identitySerialMissing()).isFalse();
    }

    @Test
    @DisplayName("HF48-1 상세가 없는 서버는 워커가 지나치므로 시한도, 접촉 상황도, 시리얼 없음 알림도 내지 않는다")
    void beforeStart_withoutDetail_showsNoWait() {
        planned(selected("F29"), selected("13.06.27"));

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2)), List.of()).firmwareFlash();

        assertThat(flash.timedWait()).isNull();
        assertThat(flash.bmcContact()).isNull();
        assertThat(flash.contactLost()).isFalse();
        assertThat(flash.identitySerialMissing()).isFalse();
    }

    @Test
    @DisplayName("HF48-1 착수 전에 회수한 서버는 워커가 다루지 않으므로 진행 중이 아니고 구간도 시한도 없다")
    void decommissionedBeforeStart_showsNoWait() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail(null);
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));
        unreached(progress, 3, now.minusSeconds(50));
        server.decommission(now);

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(progress, List.of()).firmwareFlash();

        assertThat(flash.running()).isFalse();
        assertThat(flash.stageText()).isNull();
        assertThat(flash.timedWait()).isNull();
        assertThat(flash.bmcContact()).isNull();
        assertThat(flash.identitySerialMissing()).isFalse();
    }

    @Test
    @DisplayName("HF48-1 전원을 켠 뒤 복귀를 기다리는 중에 BMC 에 닿지 못하면, 신원 확인 한도가 복귀 시한보다 이를 때 그 시각을 낸다")
    void serverReturn_lostContactShowsTheEarlierDeadline() {
        planned(selected("F29"), selected("13.06.27"));
        // 복귀 시한은 전원 투입(15분 전)에서 20분, 신원 확인 한도는 마지막 전이(26분 전)에서 BMC 굽기 시한 30분이다.
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(26));

        GuestServerDetailResponse reached = detailWith(progress, flashedAndPoweredOn());
        assertThat(reached.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.SERVER_RETURN);
        assertThat(minutesLeft(reached)).isBetween(4L, 5L);

        unreached(progress, 3, now.minusSeconds(60));
        GuestServerDetailResponse lost = detailWith(progress, flashedAndPoweredOn());
        assertThat(lost.firmwareFlash().stageText()).isEqualTo("전원을 켜고 서버 복귀를 기다리는 중");
        assertThat(lost.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_RECONTACT);
        assertThat(minutesLeft(lost)).isBetween(3L, 4L);
    }

    @Test
    @DisplayName("HF48-1 전원을 켜기 전에 BMC 에 닿지 못하면 재확인을 말하고, 복귀 시한이 먼저 오면 그 시각을 낸다")
    void beforePowerOn_lostContactShowsRecheckWithTheEarlierDeadline() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(10));
        List<ProvisioningHistory> rows = List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원 차단", now.minusMinutes(9)),
                closedAxis(ProvisioningPhaseStep.BIOS_UPDATING, "BIOS 표준", "F29", now.minusMinutes(5)),
                closedAxis(ProvisioningPhaseStep.BMC_UPDATING, "BMC 표준", "13.06.27", now.minusMinutes(8)));

        GuestServerDetailResponse reached = detailWith(progress, rows);
        assertThat(reached.firmwareFlash().stageText()).isEqualTo("전원을 곧 켭니다");
        assertThat(reached.firmwareFlash().timedWait()).isNull();

        // BMC 를 구운 지 5분이 넘어 재기동 여유가 끝났다. 세 번 닿지 못하면 경고다.
        unreached(progress, 3, now.minusSeconds(60));
        GuestServerDetailResponse lost = detailWith(progress, rows);
        assertThat(lost.firmwareFlash().stageText()).isEqualTo("BMC 신원을 다시 확인하는 중");
        // 복귀 시한은 마지막 굽기 종료(5분 전)에서 20분이라 15분 뒤이고, 신원 확인 한도는 마지막 전이(10분 전)에서 30분이라 20분 뒤다.
        assertThat(lost.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.SERVER_RETURN);
        assertThat(minutesLeft(lost)).isBetween(14L, 15L);
    }

    @Test
    @DisplayName("HF48-1 보드 시리얼이 없는 서버에는 앞서 적힌 접촉 기록을 보이지 않는다. 엔진이 신원 확인을 보내지 않는다")
    void serialMissing_hidesTheStaleContactLine() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail(null);
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusSeconds(40));
        unreached(progress, 1, now.minusSeconds(30));

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(progress, List.of()).firmwareFlash();

        assertThat(flash.identitySerialMissing()).isTrue();
        assertThat(flash.bmcContact()).isNull();
        assertThat(flash.contactLost()).isFalse();
        assertThat(flash.timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_FIRST_CONTACT);
    }

    private static com.example.serverprovision.execution.engine.firmware.FirmwareResolution markerMissing() {
        return new com.example.serverprovision.execution.engine.firmware.FirmwareResolution(
                AxisResolution.of(com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.DISABLED, "건너뜁니다."),
                AxisResolution.of(com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.MARKER_MISSING, "표식이 없습니다."));
    }

    @Test
    @DisplayName("HF48-2 자원이 막혔는데 아직 대기로 들어가지 않은 서버: 신원 확인이 아니라 자원 대기의 문구를 보이고 시한은 아직 없다")
    void blockedButNotYetHolding_speaksOfResourcesNotIdentity() {
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.of(markerMissing()));
        bmcDetail("BOARD-SERIAL-1");

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusSeconds(5)), List.of()).firmwareFlash();

        assertThat(flash.stageText()).isEqualTo("자원이 갖춰지기를 기다리는 중");
        assertThat(flash.timedWait()).isNull();
        assertThat(flash.bmcContact()).isNull();
        assertThat(flash.identitySerialMissing()).isFalse();
    }

    @Test
    @DisplayName("HF48-2 워커가 대기로 들인 뒤: 자원 대기의 문구와 대기 시한이 보이고, 목록의 표지 재료는 자원 대기다")
    void holding_showsHoldDeadlineAndHoldingSilence() {
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.of(markerMissing()));
        bmcDetail("BOARD-SERIAL-1");
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));
        progress.holdForShortage(now.minusSeconds(30));

        GuestServerDetailResponse detail = detailWith(progress, List.of());

        assertThat(detail.firmwareFlash().stageText()).isEqualTo("자원이 갖춰지기를 기다리는 중");
        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.RESOURCE_SHORTAGE);
        assertThat(detail.progress().guestSilence()).isEqualTo(com.example.serverprovision.execution.enums.GuestSilence.HOLDING);
        assertThat(detail.progress().markFailable()).isTrue();
    }

    @Test
    @DisplayName("HF48-2 굽기 수단이 없는 서버에는 구간 문구를 내지 않는다. 워커가 아무것도 하지 않는데 신원 확인 중이라고 말하지 않는다")
    void withoutProvider_showsNoStageText() {
        planned(selected("F29"), selected("13.06.27"));

        GuestServerDetailResponse.FirmwareFlash flash = detailWith(
                progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(2)), List.of()).firmwareFlash();

        assertThat(flash.stageText()).isNull();
        assertThat(flash.timedWait()).isNull();
    }

    @Test
    @DisplayName("HF48-2 복귀 대기의 남은 시간은 첫 전원 투입에서 잰다. 다시 켠 기록이 시한 시각을 뒤로 밀지 않는다")
    void serverReturn_deadlineStaysAtTheFirstPowerOn() {
        planned(selected("F29"), selected("13.06.27"));
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(26));
        List<ProvisioningHistory> rows = new java.util.ArrayList<>(flashedAndPoweredOn());   // 첫 투입은 15 분 전
        rows.add(powerEvent(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.POWER_ON, "전원 투입", now.minusMinutes(6)));
        rows.add(powerEvent(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.POWER_ON, "전원 투입", now.minusMinutes(1)));

        GuestServerDetailResponse detail = detailWith(progress, rows);

        assertThat(detail.firmwareFlash().timedWait().kind()).isEqualTo(com.example.serverprovision.execution.engine.firmware.FlashWaitKind.SERVER_RETURN);
        assertThat(minutesLeft(detail)).isBetween(4L, 5L);
    }

    @Test
    @DisplayName("HF48-2 회수한 서버는 자원 대기 중이었어도 연결 표지의 재료가 '설계가 아님' 이다. 상세와 목록이 같다")
    void decommissionedHolding_silenceIsNotExpected() {
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.of(markerMissing()));
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));
        progress.holdForShortage(now.minusSeconds(30));
        server.decommission(now);

        assertThat(detailWith(progress, List.of()).progress().guestSilence()).isEqualTo(com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED);
        // 대기 띠의 재료도 같다. 회수한 서버는 자원이 돌아와도 다시 진행하지 않으므로 '자동으로 다시 진행합니다' 를 내지 않는다(CP5 P-1).
        assertThat(detailWith(progress, List.of()).firmwarePlan().holding()).isFalse();

        given(guestServerRepository.findAllByOrderByCreatedAtDesc()).willReturn(List.of(server));
        given(detailRepository.findAllByServerIdInWithBoardModel(any())).willReturn(List.of());
        given(nicRepository.findPrimaryByServerIdIn(any())).willReturn(List.of());
        given(progressRepository.findAllByGuestServer_IdIn(any())).willReturn(List.of(progress));
        assertThat(service.findAll().getFirst().guestSilence()).isEqualTo(com.example.serverprovision.execution.enums.GuestSilence.NOT_EXPECTED);
    }


    @Test
    @DisplayName("HF48-3 세부 단계의 줄에 사건 이름을 싣는다. 굽기 기록은 사유가 신원 확인 실패와 같아도 사건 줄이 아니다")
    void stepRowsCarryEventNames() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail(null);
        ProvisioningProgress progress = flashingAt(ProvisioningPhaseStep.BMC_UPDATING, now.minusMinutes(40));
        List<ProvisioningHistory> rows = List.of(
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.HOLD_ENTERED, "BMC: 펌웨어 파일의 무결성 표식이 없습니다.", now.minusMinutes(50)),
                powerEvent(ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.POWER_OFF, "전원을 껐습니다.", now.minusMinutes(39)),
                failedFlash(ProvisioningPhaseStep.BMC_UPDATING, FlashLedger.BMC_UNREACHABLE, now.minusMinutes(5)),
                ProvisioningHistory.instant(server, ProvisioningPhaseStep.BMC_UPDATING, ProvisioningStatus.FAILED,
                        ProvisioningHistory.flashOutcomeMeta(FlashLedger.BMC_UNREACHABLE, "BMC 에 닿지 못했습니다.",
                                com.example.serverprovision.execution.engine.firmware.FlashWaitKind.BMC_RECONTACT), now.minusMinutes(1)));

        List<GuestServerDetailResponse.Step> steps = detailWith(progress, rows).steps();

        assertThat(steps).extracting(GuestServerDetailResponse.Step::eventName)
                .containsExactly("자원 대기 진입", "전원 차단", null, "BMC 신원 재확인");
        assertThat(steps).extracting(GuestServerDetailResponse.Step::displayName)
                .containsExactly("자원 대기 진입", "전원 차단", "BMC 굽기", "BMC 신원 재확인");
        assertThat(steps.get(0).shownStatus()).isNull();
        assertThat(steps.get(0).note()).isEqualTo("BMC: 펌웨어 파일의 무결성 표식이 없습니다.");
        assertThat(steps.get(2).shownStatus()).isEqualTo(ProvisioningStatus.FAILED);
    }


    @Test
    @DisplayName("HF48-3 자원 대기 서버의 굽기 판은 대기 진입 줄이 있든 없든 같다. 사건 줄은 판의 판독을 바꾸지 않는다")
    void holdingCard_isTheSameWithOrWithoutTheHoldEnteredRow() {
        given(firmwareResolutionProvider.resolveFor(any())).willReturn(Optional.of(markerMissing()));
        bmcDetail(null);
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));
        progress.holdForShortage(now.minusSeconds(30));

        GuestServerDetailResponse.FirmwareFlash withoutRow = detailWith(progress, List.of()).firmwareFlash();
        GuestServerDetailResponse.FirmwareFlash withRow = detailWith(progress, List.of(powerEvent(
                ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.HOLD_ENTERED, "BMC: 표식이 없습니다.", now.minusSeconds(30)))).firmwareFlash();

        assertThat(withRow).isEqualTo(withoutRow);
        assertThat(withRow.stageText()).isEqualTo("자원이 갖춰지기를 기다리는 중");
    }

    @Test
    @DisplayName("HF51-2 착수 전 서버의 굽기 판은 단계 진입 줄이 있든 없든 같다. 진입 줄은 굽기를 시작한 증거가 아니다")
    void beforeStartCard_isTheSameWithOrWithoutTheEntryRow() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail("BOARD-SERIAL-1");
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));

        GuestServerDetailResponse.FirmwareFlash withoutRow = detailWith(progress, List.of()).firmwareFlash();
        GuestServerDetailResponse.FirmwareFlash withRow = detailWith(progress, List.of(powerEvent(
                ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.PHASE_ENTERED, "단계를 시작했습니다.", now.minusMinutes(1)))).firmwareFlash();

        assertThat(withRow).isEqualTo(withoutRow);
        assertThat(withRow.stageText()).isEqualTo("BMC 신원을 확인하는 중");
    }

    @Test
    @DisplayName("HF48-3 첫 신원 확인을 기다리는 서버의 굽기 판은 단절 줄이 있든 없든 같다")
    void firstContactCard_isTheSameWithOrWithoutTheLostRow() {
        planned(selected("F29"), selected("13.06.27"));
        bmcDetail("BOARD-SERIAL-1");
        ProvisioningProgress progress = progressAt(ProvisioningPhaseStep.BIOS_UPDATING, now.minusMinutes(1));

        GuestServerDetailResponse.FirmwareFlash withoutRow = detailWith(progress, List.of()).firmwareFlash();
        GuestServerDetailResponse.FirmwareFlash withRow = detailWith(progress, List.of(powerEvent(
                ProvisioningPhaseStep.BIOS_UPDATING, FlashLedger.BMC_LOST, "BMC 에 닿지 못해 다시 시도합니다.", now.minusSeconds(50)))).firmwareFlash();

        assertThat(withRow).isEqualTo(withoutRow);
        assertThat(withRow.stageText()).isEqualTo("BMC 신원을 확인하는 중");
    }
}
