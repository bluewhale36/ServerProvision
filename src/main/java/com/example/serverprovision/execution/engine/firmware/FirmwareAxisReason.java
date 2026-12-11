package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.firmware.AxisResolution.AxisOutcome;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 펌웨어 축 판정 사유(E2-1-b 진리표) — 사유마다 <b>결과 등급과 사용자 문구를 자기가 든다</b>.
 * 소비처(화면 카드 · 대기 스크립트 · 로그)가 사유를 보고 다시 분기하지 않게 하기 위함이며,
 * 사유가 늘어도 소비처는 자라지 않는다(RedfishError 선례와 같은 관례).
 *
 * <p>건너뜀(SKIPPED)과 차단(BLOCKED)의 경계는 "그 축을 포기하면 나머지를 진행할 수 있는가" 다.
 * 후보가 없거나 지정한 자원이 사라진 것은 그 축만 포기하면 되지만, 무결성이 깨진 재료는 계보를
 * 확인할 수 없어 굽는 행위 자체를 시작하면 안 된다.</p>
 */
@RequiredArgsConstructor
@Getter
public enum FirmwareAxisReason {

    /** 등록이 아예 없는 경우와 전부 비활성인 경우를 함께 덮는다 — 둘 다 "지금 쓸 수 있는 것이 없다" 이다. */
    NO_CANDIDATE(AxisOutcome.SKIPPED, "이 보드에 쓸 수 있는 펌웨어가 없어 건너뜁니다",
            "이 메인보드에 승인되고 활성인 펌웨어가 없습니다."),
    REFERENCE_GONE(AxisOutcome.SKIPPED, "정의서가 지정한 펌웨어가 삭제돼 건너뜁니다",
            "정의서가 지정한 펌웨어가 삭제되었습니다."),
    DISABLED(AxisOutcome.SKIPPED, "정의서가 지정한 펌웨어가 비활성이라 건너뜁니다",
            "정의서가 지정한 펌웨어가 비활성 상태입니다."),
    /** 정의서가 지정한 BIOS 펌웨어의 승인이 취소됐거나 아직 승인 전이다. 최신을 고른 정의서에서는 후보에서 빠질 뿐이다. */
    NOT_APPROVED(AxisOutcome.SKIPPED, "정의서가 지정한 펌웨어가 승인되지 않아 건너뜁니다",
            "정의서가 지정한 펌웨어가 승인되지 않았습니다."),
    FILE_MISSING(AxisOutcome.SKIPPED, "펌웨어 파일을 찾을 수 없어 건너뜁니다",
            "펌웨어 파일을 찾을 수 없습니다."),

    MARKER_MISSING(AxisOutcome.BLOCKED, "펌웨어 파일의 무결성 표식이 없어 쓸 수 없습니다",
            "펌웨어 파일의 무결성 표식이 없습니다."),
    SIGNATURE_INVALID(AxisOutcome.BLOCKED, "펌웨어 파일이 변조됐거나 손상돼 쓸 수 없습니다(무결성 표식 불일치)",
            "펌웨어 파일이 변조됐거나 손상됐습니다."),
    BOARD_MISMATCH(AxisOutcome.BLOCKED, "정의서가 지정한 메인보드가 이 서버의 보드와 다릅니다",
            "정의서가 지정한 메인보드가 이 서버의 메인보드와 다릅니다."),

    /**
     * BIOS 설정이 뒤따르는 할당인데 그 설정을 적용할 BIOS 펌웨어를 구울 수 없다. 구울 수 없는 경우와 템플릿이 그 펌웨어와
     * 맞지 않는 경우를 함께 덮는다. 무엇이 왜 그런지는 판정한 쪽이 지은 문장이 말하고, 아래 문장은 그 문장이 없을 때만 쓴다.
     */
    BIOS_SETTING_BLOCKED(AxisOutcome.BLOCKED, "BIOS 설정을 적용할 BIOS 펌웨어를 구울 수 없습니다",
            "BIOS 설정을 적용할 BIOS 펌웨어를 구울 수 없습니다.") {
        @Override
        public boolean skippableAfterStart() {
            return false;
        }
    };

    private final AxisOutcome outcome;
    private final String userMessage;

    /**
     * 원인만 말하는 문장. 그 축을 건너뛸 수 없는 자리가 쓴다. BIOS 설정이 뒤따르는 할당의 개시 판정이 그렇다.
     * {@link #userMessage} 는 결과(건너뜀, 쓸 수 없음)까지 말하므로 막는 자리의 문장과 부딪힌다.
     */
    private final String cause;

    /**
     * 굽기에 착수한 뒤 이 사유를 만났을 때 그 펌웨어의 굽기만 건너뛰어도 되는가.
     * 뒤 단계가 그 굽기에 기대는 사유만 아니라고 답한다. 그 경우 건너뛰면 구워지지 않은 펌웨어 위에서 뒤 단계가 돈다.
     */
    public boolean skippableAfterStart() {
        return true;
    }
}
