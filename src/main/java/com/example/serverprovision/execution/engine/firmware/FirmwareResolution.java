package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.phase.PhaseReadiness;
import com.example.serverprovision.execution.engine.phase.ReadinessGrade;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 펌웨어 갱신 단계의 해석 결과(E2-1-b). BIOS 와 BMC 의 결과를 묶고 단계 등급을 그로부터 낸다.
 * 저장하지 않고 폴링마다 다시 계산한다. 판정과 소비 사이에 자원이 바뀌는 시간차를 없애기 위해서다.
 *
 * <p>앞 시도에서 이미 처리된 펌웨어는 엔진이 다시 굽지 않는다. 그 펌웨어의 자원이 지금 어떤 상태든 남은 일과 상관없으므로
 * 등급, 근거, 대기 사유는 남은 펌웨어만 본다(HF70). 보지 않으면 다 구운 BIOS 의 승인을 기다리느라 재시도가 멈춘다.</p>
 *
 * @param settled 이미 처리되어 다시 굽지 않을 펌웨어. {@link FlashLedger#settledAxesOf} 가 원장에서 읽는다
 */
public record FirmwareResolution(AxisResolution bios, AxisResolution bmc, Set<FirmwareAxis> settled) {

    private static final String WIRE_SETTLED = "DONE";

    /** 아직 아무것도 굽지 않은 서버의 해석. */
    public FirmwareResolution(AxisResolution bios, AxisResolution bmc) {
        this(bios, bmc, Set.of());
    }

    public FirmwareResolution withSettled(Set<FirmwareAxis> settledAxes) {
        return new FirmwareResolution(bios, bmc, Set.copyOf(settledAxes));
    }

    /** 단계 등급. 남은 펌웨어 가운데 차단이 있으면 BLOCKED, 건너뛸 것이 있으면 DEGRADED, 그 밖에는(남은 것이 없어도) READY 다. */
    public ReadinessGrade grade() {
        if (remaining().map(this::resolutionOf).anyMatch(AxisResolution::isBlocked)) {
            return ReadinessGrade.BLOCKED;
        }
        return remaining().map(this::resolutionOf).allMatch(AxisResolution::isSelected)
                ? ReadinessGrade.READY : ReadinessGrade.DEGRADED;
    }

    /** 등급의 근거. 남은 펌웨어 가운데 굽지 못하는 것만 싣는다. READY 면 빈 목록이다. */
    public List<String> notes() {
        return remaining()
                .filter(axis -> !resolutionOf(axis).isSelected())
                .map(axis -> resolutionOf(axis).message(axis.label()))
                .toList();
    }

    /** 막힌 쪽마다 그 까닭을 이은 글. 막힌 쪽이 없으면 빈 글이다. 자원 대기에 들어간 까닭을 원장에 적을 때 쓴다. */
    public String blockedCauses() {
        return remaining()
                .filter(axis -> resolutionOf(axis).isBlocked())
                .map(axis -> resolutionOf(axis).labeledCause(axis.label()))
                .collect(Collectors.joining(" "));
    }

    /** 프로비저닝 개시를 막는 사유의 문장들. 없으면 빈 목록이다. 개시 버튼과 개시 요청 가드가 함께 읽는다. */
    public List<String> startBlocks() {
        return Arrays.stream(FirmwareAxis.values())
                .map(axis -> resolutionOf(axis).startBlock(axis.label()))
                .flatMap(Optional::stream)
                .toList();
    }

    public PhaseReadiness toReadiness() {
        return PhaseReadiness.of(grade(), notes(), wireSummary());
    }

    /**
     * 게스트 콘솔과 iPXE 스크립트에 실을 ASCII 요약. 선택됐으면 버전, 이미 처리됐으면 DONE, 아니면 사유 코드다.
     * 게스트 콘솔에는 한글 글꼴이 없어 코드로 싣는다.
     */
    public String wireSummary() {
        return Arrays.stream(FirmwareAxis.values())
                .map(axis -> axis.label() + "=" + wire(axis))
                .collect(Collectors.joining(" "));
    }

    private String wire(FirmwareAxis axis) {
        if (settled.contains(axis)) {
            return WIRE_SETTLED;
        }
        AxisResolution resolution = resolutionOf(axis);
        return resolution.isSelected() ? resolution.display() : resolution.reason().name();
    }

    private Stream<FirmwareAxis> remaining() {
        return Arrays.stream(FirmwareAxis.values()).filter(axis -> !settled.contains(axis));
    }

    private AxisResolution resolutionOf(FirmwareAxis axis) {
        return axis.resolutionOf(this);
    }
}
