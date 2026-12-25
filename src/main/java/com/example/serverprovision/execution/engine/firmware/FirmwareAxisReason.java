package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.engine.firmware.AxisResolution.AxisOutcome;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Optional;

/**
 * 펌웨어 축 판정 사유(E2-1-b 진리표) — 사유마다 <b>결과 등급과 사용자 문구를 자기가 든다</b>.
 * 소비처(화면 카드 · 대기 스크립트 · 로그)가 사유를 보고 다시 분기하지 않게 하기 위함이며,
 * 사유가 늘어도 소비처는 자라지 않는다(RedfishError 선례와 같은 관례).
 *
 * <p>건너뜀(SKIPPED)과 차단(BLOCKED)의 경계는 "그 축을 포기하면 나머지를 진행할 수 있는가" 다.
 * 후보가 없거나 지정한 자원이 사라진 것은 그 축만 포기하면 되지만, 무결성이 깨진 재료는 계보를
 * 확인할 수 없어 굽는 행위 자체를 시작하면 안 된다. 지정한 펌웨어의 승인이 없는 것도 차단이다.
 * 승인은 다시 받으면 돌아오는 상태라, 포기하고 지나가면 기다리면 구웠을 펌웨어를 굽지 않고 끝난다.</p>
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
    FILE_MISSING(AxisOutcome.SKIPPED, "펌웨어 파일을 찾을 수 없어 건너뜁니다",
            "펌웨어 파일을 찾을 수 없습니다."),

    MARKER_MISSING(AxisOutcome.BLOCKED, "펌웨어 파일의 무결성 표식이 없어 쓸 수 없습니다",
            "펌웨어 파일의 무결성 표식이 없습니다."),
    SIGNATURE_INVALID(AxisOutcome.BLOCKED, "펌웨어 파일이 변조됐거나 손상돼 쓸 수 없습니다(무결성 표식 불일치)",
            "펌웨어 파일이 변조됐거나 손상됐습니다."),
    /**
     * 정밀 점검이 이 펌웨어의 내용이 등록한 때와 다르다고 표시했고 그 표시가 아직 닫히지 않았다(HF67).
     * 차단 사유 가운데 이것만 개시도 막는다. 내용이 확인되지 않은 파일은 기다려도 저절로 풀리지 않고 운영자의 판단이 있어야 한다.
     */
    CONTENT_CHANGED(AxisOutcome.BLOCKED, "펌웨어 파일의 내용이 등록한 때와 달라 쓸 수 없습니다(내용 변경)",
            "펌웨어 파일의 내용이 등록한 때와 달라 자원 무결성 점검에서 내용 변경을 해결해야 합니다.") {
        @Override
        public Optional<String> startBlock(String axisLabel) {
            return Optional.of(axisLabel + " " + getCause());
        }
    },
    /**
     * 정의서가 지정한 BIOS 펌웨어의 승인이 취소됐거나 아직 승인 전이다. 최신을 고른 정의서에서는 후보에서 빠질 뿐이다.
     * 건너뛰지 않고 기다린다(HF67). 건너뛰면 그 서버는 BIOS 를 굽지 않은 채 끝나 회수하고 다시 프로비저닝해야 한다.
     * 다시 승인하면 운영자 조작 없이 이어 간다. 내용 변경을 수용한 펌웨어가 자료를 다시 받아 승인될 때까지가 이 대기다.
     */
    NOT_APPROVED(AxisOutcome.BLOCKED, "정의서가 지정한 펌웨어가 승인되지 않아 쓸 수 없습니다",
            "정의서가 지정한 펌웨어가 승인되지 않았습니다."),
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

    /**
     * 이 사유가 프로비저닝 개시를 막으면 그 사유 문장. 기본은 막지 않는다. 다른 차단 사유는 개시를 받고 굽기 단계 앞에서 기다린다.
     * 화면의 개시 버튼과 개시 요청 가드가 이 문장을 함께 쓴다.
     *
     * @param axisLabel 어느 펌웨어인지(BIOS, BMC)
     */
    public Optional<String> startBlock(String axisLabel) {
        return Optional.empty();
    }
}
