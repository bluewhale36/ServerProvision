package com.example.serverprovision.execution.engine.firmware;

/**
 * 결과를 모르는 굽기 요청에 내린 판정을 받는 자리. {@link FlashRequestConfirmation} 이 넷 가운데 하나를 부른다.
 * 프로비저닝의 굽기와 BIOS 자료 수집의 굽기가 각자의 기록에 맞게 구현한다.
 */
public interface FlashRequestVerdict {

    /** BMC 가 굽는 중이다. 찾은 작업 경로를 기록에 적어 다음 주기부터 그 경로로 진행을 읽는다. */
    void resumeWith(String taskPath);

    /** BMC 가 굽기를 시작하지 않았다. 굽지 못한 실패로 닫는다. 이미지 토큰은 판정이 이미 거뒀다. */
    void notStarted();

    /** 굽기 시한이 지나도록 확인하지 못했다. BMC 가 굽는 중일 수 있는 실패로 닫는다. */
    void unsettled();

    /** 아직 판정할 수 없다. 기록을 열어 둔 채 다음 주기에 다시 본다. */
    void keepWaiting();

    /** 판정에 쓴 Task 조회의 결과를 알린다. BMC 에 닿았는지를 기록하는 쪽만 받는다. */
    default void observed(FlashTaskLookup lookup) {
    }
}
