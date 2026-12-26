package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.global.exception.UserFacingMessage;
import java.util.Optional;

/**
 * 한 축(BIOS · BMC)의 해석 결과(E2-1-b). 선택됐으면 무엇이 선택됐는지를, 아니면 왜 그런지를 든다.
 *
 * @param outcome    결과 — 사유가 있으면 사유가 정한다(분기 대신 enum 보유값)
 * @param firmwareId 선택된 자원 id (SELECTED 만)
 * @param display    표시명 (SELECTED 만) — 예 "F27"
 * @param imagePath  굽을 파일의 서버 로컬 경로 (SELECTED 만) — 집행이 이 파일을 HTTP 로 내주고
 *                   BMC 가 당겨 간다(E2-2 D-5). 판정 시점에 존재를 이미 확인했으므로 그때 함께 싣는다
 * @param reason     사유 (SELECTED 는 null)
 * @param boardModelName 자원이 속한 보드 모델 이름 (SELECTED · 있을 때만) — 화면 표기 "BIOS F29 (MS04-CE0) 적용 예정"
 * @param explanation 사유를 풀어 쓴 문장. 판정한 쪽이 지어 넘긴 경우에만 있고, 없으면 사유의 고정 문구를 쓴다
 */
public record AxisResolution(AxisOutcome outcome, Long firmwareId, String resourceName, String display,
                             String imagePath, FirmwareAxisReason reason, String boardModelName, String explanation) {

    public enum AxisOutcome { SELECTED, SKIPPED, BLOCKED }

    /** 이름 없는 변형 — 구 호출부 · 테스트 호환(화면은 버전만 표기). */
    public static AxisResolution selected(Long firmwareId, String display, String imagePath) {
        return selected(firmwareId, null, display, imagePath);
    }

    /** 보드 이름까지 싣는 변형(2026-09-17) — 화면의 "적용 예정" 줄이 어느 보드의 펌웨어인지 함께 말한다. */
    public static AxisResolution selected(Long firmwareId, String resourceName, String boardModelName, String display,
                                          String imagePath) {
        return new AxisResolution(AxisOutcome.SELECTED, firmwareId, resourceName, display, imagePath, null, boardModelName, null);
    }

    /** 자원 이름을 함께 싣는 변형(E2-4 R7) — 화면 표기는 "이름 (버전)", 대조 재료는 버전 그대로. */
    public static AxisResolution selected(Long firmwareId, String resourceName, String display, String imagePath) {
        return new AxisResolution(AxisOutcome.SELECTED, firmwareId, resourceName, display, imagePath, null, null, null);
    }

    /** 사유로부터 결과 등급을 받는다 — 사유와 등급이 어긋날 자리를 없앤다. */
    public static AxisResolution of(FirmwareAxisReason reason) {
        return of(reason, null);
    }

    /** 문장을 판정한 쪽이 지어 넘기는 변형. 템플릿 이름이나 버전처럼 그때의 값이 문장에 들어갈 때 쓴다. */
    public static AxisResolution of(FirmwareAxisReason reason, String explanation) {
        return new AxisResolution(reason.getOutcome(), null, null, null, null, reason, null, explanation);
    }

    /** 표시 라벨(E2-4 R7) — "이름 (버전)". 이름이 없으면 버전만(구 데이터 호환). */
    public String displayLabel() {
        return labelOf(resourceName, display);
    }

    /** 펌웨어의 이름과 버전을 화면에 적는 꼴. 구울 것과 이미 구운 것(원장)이 같은 꼴로 보이게 함께 쓴다. */
    public static String labelOf(String resourceName, String version) {
        return resourceName == null || version == null ? version : resourceName + " (" + version + ")";
    }

    public boolean isSelected() {
        return outcome == AxisOutcome.SELECTED;
    }

    public boolean isBlocked() {
        return outcome == AxisOutcome.BLOCKED;
    }

    /**
     * 굽지 못하는 원인의 문장. 판정한 쪽이 지은 문장이 있으면 그것이고, 없으면 사유의 원인 문장(결과를 말하지 않는 쪽)이다.
     * 원장의 줄에 쓴다. 그 줄은 건너뛰었는지 기다리는지를 앞 칸이 말한다. 굽기로 정해진 쪽에는 부르지 않는다.
     */
    public String cause() {
        return UserFacingMessage.sentence(explanation != null ? explanation : reason.getCause());
    }

    /**
     * 자원 대기에 들어간 까닭을 적을 때의 한 마디. 사유의 원인 문장에는 어느 펌웨어인지를 앞에 붙인다.
     * 판정한 쪽이 지은 문장은 스스로 그 펌웨어를 말하므로 그대로 쓴다. 붙이면 같은 이름이 한 줄에 되풀이된다.
     */
    public String labeledCause(String axisLabel) {
        return explanation != null ? cause() : axisLabel + ": " + cause();
    }

    /**
     * 굽지 못해 실패로 닫는 줄의 사유 문장. 이 사유는 펌웨어 이름이 없는 실패 띠에도 그대로 나간다.
     * 사유의 고정 문장에는 어느 펌웨어인지를 앞에 붙이고, 판정한 쪽이 지은 문장은 스스로 말하므로 그대로 쓴다.
     */
    public String failureSentence(String axisLabel) {
        return UserFacingMessage.sentence(explanation != null ? explanation : axisLabel + ": " + reason.getUserMessage());
    }

    /** 이 결과가 프로비저닝 개시를 막으면 그 사유 문장. 막는지는 사유가 스스로 답한다. */
    public Optional<String> startBlock(String axisLabel) {
        return reason == null ? Optional.empty() : reason.startBlock(axisLabel);
    }

    /** 화면 · 스크립트가 쓰는 한 줄 — 선택이면 "이름 (버전)" 표기(E2-4 R7). */
    public String message(String axisLabel) {
        if (!isSelected()) {
            return axisLabel + ": " + (explanation != null ? explanation : reason.getUserMessage());
        }
        // S22-3 — 보드 이름은 서버 정보 카드가 이미 말하므로 이 줄에서는 뺐다(SD-190).
        return axisLabel + " " + displayLabel() + " 적용 예정";
    }
}
