package com.example.serverprovision.execution.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 게스트가 조용한 것이 설계인가, 그렇다면 어떤 까닭인가. 연결 표지가 '연결 단절' 대신 그 까닭을 보인다.
 * 표지의 문구 키와 색을 상수가 자기 값으로 들어, 템플릿이 까닭마다 갈래를 늘리지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum GuestSilence {

    /** 조용하면 끊어진 것이다. */
    NOT_EXPECTED(null, null, null),

    /** 펌웨어 업데이트 단계에서 워커가 전원을 다루는 동안. 게스트가 할 일이 없다. */
    WORKER_DRIVING("provisioning.contact.flashing", "provisioning.contact.flashing.short", "n-badge-blue"),

    /** OS 설치 파일을 내준 뒤. 설치 프로그램이 파일을 받아 가는 것은 접촉으로 세지 않아 정상 설치도 끝까지 조용하다. 멈춘 설치는 시한과 오류 보고가 잡는다(HF72). */
    INSTALLING("provisioning.contact.installing", "provisioning.contact.installing.short", "n-badge-blue"),

    /** 펌웨어 업데이트 단계의 자원 대기. 사람이 자원을 되살리면 워커가 서버와 상관없이 대기를 푼다. 회수한 서버는 여기 들지 않는다. */
    HOLDING("provisioning.contact.holding", "provisioning.contact.holding.short", "n-badge-orange");

    private final String messageKey;
    private final String shortMessageKey;
    private final String badgeClass;

    /** 서버 상세의 머리 띠에도 보이는가. 자원 대기는 맨 위의 띠가 이미 말하므로 머리에서는 뺀다. */
    public boolean isShownInHeader() {
        return this == WORKER_DRIVING;
    }

    public boolean isExpected() {
        return this != NOT_EXPECTED;
    }
}
