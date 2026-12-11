package com.example.serverprovision.execution.collection.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** BIOS 자료 수집 한 건이 지금 어디까지 왔는가. 실행기는 이 값으로 다음에 할 일을 고른다. */
@Getter
@RequiredArgsConstructor
public enum BiosCollectionStage {

    REQUESTED("요청"),
    POWERED_OFF("전원 차단"),
    FLASHING("굽는 중"),
    FLASHED("굽기 완료"),
    AWAITING_RETURN("복귀 대기"),
    /** 구운 버전을 확인했다. 이어서 BMC 에서 자료 둘을 받는다. */
    VERIFIED("버전 확인 완료"),
    /** 받은 자료 둘을 그 펌웨어의 자료로 저장했다. 수집의 끝이다. */
    STORED("자료 저장 완료"),
    /** 굽기 전에 그만두게 되어 꺼 둔 전원을 다시 켜는 중이다. */
    ABORTING("전원 되돌리는 중");

    private final String label;
}
