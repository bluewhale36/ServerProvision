package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.engine.phase.PhaseHaltCause;

import java.util.Arrays;
import java.util.Optional;

/**
 * 모든 계열이 함께 쓰는 실패 사유(E4-1-a-3 · E4-1-a-4 의 원장 사유를 E4-1-b-4-2 에서 타입으로 옮김). 원장에 문구를 적지 않는 사유는
 * 상수가 화면 문구의 메시지 키를 준다.
 */
public enum OsInstallFailure implements OsInstallFailureReason {

    /** 서빙 시각부터 설치 시한이 지났다(재진입 판정 또는 스윕). */
    INSTALL_TIMEOUT("provisioning.os.install.progress.failed.timeout"),
    /** 재진입 횟수가 상한을 넘었다 — 재PXE 루프. */
    REPXE_LOOP("provisioning.os.install.progress.failed.loop"),
    /** 운영자 수동 실패 전환이 열린 서빙 행을 닫았다. */
    OPERATOR("provisioning.os.install.progress.failed.operator", PhaseHaltCause.OPERATOR_FAILED),
    /** 서버 회수가 열린 서빙 행을 닫았다. */
    DECOMMISSIONED("provisioning.os.install.progress.failed.decommissioned", PhaseHaltCause.DECOMMISSIONED),
    /** 결손 대기 시한 만료가 열린 행을 닫았다. 대기는 착수 전에만 들어가므로 정상 흐름에서는 닫을 행이 없다(남은 옛 행 대비). */
    HOLD_EXPIRED(OsInstallFailure.GENERIC_MESSAGE_KEY, PhaseHaltCause.HOLD_EXPIRED),
    /** 새 서빙이 시작될 때 아직 열려 있던 옛 행을 닫았다. */
    SUPERSEDED(OsInstallFailure.GENERIC_MESSAGE_KEY),
    /** 설치 프로그램이 오류를 보고했다(Ubuntu error-commands E4-1-c-5, 뒤에 RHEL %onerror). 로그 끝은 원장 meta installerLog 에 남는다. */
    INSTALLER_ERROR(OsInstallFailure.GENERIC_MESSAGE_KEY) {
        @Override
        public Optional<String> screenMessage() {
            return Optional.of("설치 프로그램이 오류로 멈췄습니다. 서버의 설치 로그를 확인해야 합니다.");
        }
    };

    private static final String GENERIC_MESSAGE_KEY = "provisioning.os.install.progress.failed.unknown";

    private final String messageKey;
    private final PhaseHaltCause haltCause;   // 게스트 보고 없이 멈춘 사유로 닫을 때 쓰는 상수만 값이 있다

    OsInstallFailure(String messageKey) {
        this(messageKey, null);
    }

    OsInstallFailure(String messageKey, PhaseHaltCause haltCause) {
        this.messageKey = messageKey;
        this.haltCause = haltCause;
    }

    @Override
    public String code() {
        return name();
    }

    /** 진행이 그 사유로 멈췄을 때 열린 행을 닫을 사유. */
    public static OsInstallFailure closing(PhaseHaltCause cause) {
        return Arrays.stream(values()).filter(f -> f.haltCause == cause).findFirst()
                .orElseThrow(() -> new IllegalStateException("닫을 사유가 정해지지 않은 멈춤 사유 : " + cause));
    }

    /** 원장 사유 코드의 화면 문구 키. 이 enum 의 상수가 아닌 코드(계열 사유, 옛 행)는 일반 문구다. */
    public static String messageKeyOf(String code) {
        return Arrays.stream(values()).filter(f -> f.name().equals(code)).findFirst()
                .map(f -> f.messageKey).orElse(GENERIC_MESSAGE_KEY);
    }
}
