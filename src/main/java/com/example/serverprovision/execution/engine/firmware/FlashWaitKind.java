package com.example.serverprovision.execution.engine.firmware;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 펌웨어 업데이트 단계에서 엔진이 시한을 재는 대기의 종류. 시한이 지나면 모두 실패로 닫힌다. */
@Getter
@RequiredArgsConstructor
public enum FlashWaitKind {

    /** 착수 전 BMC 신원 확인. 첫 접촉 한도를 잰다. */
    BMC_FIRST_CONTACT("BMC 신원 확인"),

    /** 굽기 기록이 열려 있다. 그 펌웨어의 굽기 시한을 잰다. */
    FLASHING("펌웨어 굽기"),

    /** 착수한 뒤의 신원 확인이 닿지 못하고 있다. 굽기 사이, 전원 투입 전후, 반영 확인 전이다. */
    BMC_RECONTACT("BMC 신원 재확인"),

    /** 전원을 켠 뒤 서버가 돌아오기를 기다린다. */
    SERVER_RETURN("서버 복귀"),

    /** 자원 결손 대기. 사람이 자원을 되살려야 풀린다. */
    RESOURCE_SHORTAGE("자원 대기");

    /** 화면 이름. 이 대기를 닫은 실패의 줄이 세부 단계 표의 첫 칸에 쓴다. */
    private final String description;

    /** 원장에 적힌 이름으로 찾는다. 적히지 않았거나 모르는 이름이면 비어 있다. */
    public static java.util.Optional<FlashWaitKind> ofName(String name) {
        return java.util.Arrays.stream(values()).filter(kind -> kind.name().equals(name)).findFirst();
    }
}
