package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.FirmwareFailureKind;
import com.example.serverprovision.execution.engine.firmware.FlashLedger;
import com.example.serverprovision.execution.engine.osinstall.InstallerErrorCause;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.enums.RetryBlock;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 운영자 재시도 가능 판정(E2-1-b CP5 결함 F-1 정정) — 화면의 버튼 노출과 서버 409 가드가 <b>이 한
 * 지점</b>을 함께 호출한다(UI 차단 조건 = 서버 가드 조건).
 *
 * <p>왜 도메인 메서드가 아니라 별도 컴포넌트인가 — 차단 여부는 "커서가 펌웨어 step 인가" 만으로는
 * 판정할 수 없기 때문이다. 펌웨어 flash 실패를 막는 이유는 원인 미상 재-flash 가 장비를 못 쓰게 만들 수
 * 있어서인데(DEC-4), 자원 결손 시한 만료(E2-1-b)는 <b>flash 를 한 번도 시도하지 않은 실패</b>다. 둘을
 * 가르는 사실은 원장에 있고(실패 행의 origin), 엔티티는 원장을 모른다.</p>
 *
 * <p>이 구분이 없으면 이 슬라이스의 약속이 끊긴다 — 자원을 되살린 운영자에게 화면상 복귀 경로가
 * 사라지기 때문이다(CP5 A6 에서 실측).</p>
 */
@Component
@RequiredArgsConstructor
public class RetryPolicy {

    private final ProvisioningHistoryRepository provisioningHistoryRepository;

    /** 화면 · 가드 공용 진입점. 원장을 이미 들고 있는 호출자는 아래 오버로드로 재조회를 피한다. */
    public Optional<RetryBlock> blockOf(ProvisioningProgress progress) {
        if (progress == null || !progress.isFailed()) {
            return Optional.empty();
        }
        return RetryBlock.ofFailedPhase(progress.currentPhase()).or(() -> ledgerBlockCandidate(progress)
                ? ledgerBlock(progress, provisioningHistoryRepository.findAllByServerIdOrderByStartedAt(progress.getGuestServer().getId()))
                : Optional.empty());
    }

    public Optional<RetryBlock> blockOf(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        if (progress == null || !progress.isFailed()) {
            return Optional.empty();
        }
        return RetryBlock.ofFailedPhase(progress.currentPhase()).or(() -> ledgerBlock(progress, history));
    }

    /** 원장 사실로 가르는 막음 — 펌웨어 단계의 실패 종류(HF44)와 OS 설치의 정의서 탓 실패(HF56). */
    private Optional<RetryBlock> ledgerBlock(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        return firmwareBlock(progress, history).or(() -> installBlock(progress, history));
    }

    /** 원장을 읽어야 가를 수 있는 실패인가. 아니면 원장을 묻지도 않는다. */
    private static boolean ledgerBlockCandidate(ProvisioningProgress progress) {
        return blockCandidate(progress) || installBlockCandidate(progress);
    }

    /** 실패 시각에 닫힌 실패 행들. 예전 회차의 실패 행이 이번 판정을 바꾸지 않게 같은 시각만 본다. */
    private static java.util.stream.Stream<ProvisioningHistory> rowsClosedAtFailure(ProvisioningProgress progress,
                                                                                   List<ProvisioningHistory> history) {
        return history.stream()
                .filter(row -> row.getStatus() == ProvisioningStatus.FAILED)
                .filter(row -> progress.getFailedAt().equals(row.getFinishedAt()));
    }

    /**
     * OS 설치가 설치 프로그램 오류로 실패했고 그 원인이 정의서 탓이면 막는다(HF56). 실패 시각에 닫힌 행의 원인 기록을 읽고, 기록이 없으면
     * (옛 행, 다른 사유) 막지 않는다. 원인을 모르는 실패는 일시적일 수 있어 재시도를 연다.
     */
    private Optional<RetryBlock> installBlock(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        if (!installBlockCandidate(progress)) {
            return Optional.empty();
        }
        return rowsClosedAtFailure(progress, history)
                .map(row -> InstallerErrorCause.fromMeta(row.installerCause()))
                .flatMap(cause -> cause.retryBlock().stream())
                .findFirst();
    }

    private static boolean installBlockCandidate(ProvisioningProgress progress) {
        return progress != null && progress.isFailed() && progress.currentPhase() == ProvisioningPhase.OS_INSTALLING;
    }

    public boolean isBlocked(ProvisioningProgress progress) {
        return blockOf(progress).isPresent();
    }

    public boolean isBlocked(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        return blockOf(progress, history).isPresent();
    }

    public boolean isRetryable(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        return progress != null && progress.isFailed() && !isBlocked(progress, history);
    }

    // 펌웨어 단계의 실패는 종류에 따라 갈린다. 굽기 전이나 다 구운 뒤에 멈춘 실패는 이어 갈 수 있고,
    // 굽지 못한 실패와 굽는 중의 실패는 종류가 가진 사유로 막는다(HF44).
    private Optional<RetryBlock> firmwareBlock(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        return blockCandidate(progress) ? failureKindOf(progress, history).retryBlock() : Optional.empty();
    }

    /** 차단 후보 — 실패했고 그 지점이 펌웨어 flash step 이다(커서 = 실패 지점, ES-2 D-5). */
    private static boolean blockCandidate(ProvisioningProgress progress) {
        return progress != null && progress.isFailed() && progress.isFirmwarePhaseFailure();
    }

    /**
     * 실패 시각에 닫힌 실패 행으로 실패의 종류를 읽는다. 행이 여럿이면 가장 엄한 종류를 따르고,
     * 행을 찾지 못하면 굽는 중의 실패로 본다. 재시도를 여는 판정이라 모르면 막는다.
     * 굽기 기록이 열린 채 남아 있으면 실패 행이 무엇이든 굽는 중의 실패다.
     */
    private FirmwareFailureKind failureKindOf(ProvisioningProgress progress, List<ProvisioningHistory> history) {
        if (history.stream().anyMatch(RetryPolicy::isOpenFlashRecord)) {
            return FirmwareFailureKind.FLASH_UNCERTAIN;
        }
        return rowsClosedAtFailure(progress, history)
                .map(FlashLedger::failureKindOf)
                .max(Comparator.naturalOrder())
                .orElse(FirmwareFailureKind.FLASH_UNCERTAIN);
    }

    private static boolean isOpenFlashRecord(ProvisioningHistory row) {
        return row.isFlashRecord() && row.isOpen();
    }
}
