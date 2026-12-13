package com.example.serverprovision.execution.engine.firmware;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.function.Supplier;

/**
 * BMC 신원을 확인하지 못한 까닭. 신원 결과는 {@link BmcIdentity#UNREACHABLE} 하나로 같아도 운영자가 볼 곳이 다르다.
 * BMC 에 연결하지 못한 것만 접촉 실패로 센다.
 */
@Getter
@RequiredArgsConstructor
public enum IdentityFailure {

    /** 확인했다. 맞았거나 다른 장비가 답했다. */
    NONE(BmcContactEffect.NONE, null),

    /** 대조할 보드 시리얼이 없어 요청을 보내지 않았다. */
    NO_EXPECTED_SERIAL(BmcContactEffect.NONE, "보드 시리얼이 없어 BMC 신원을 확인하지 못했습니다. 진단을 다시 수집해야 합니다."),

    /** BMC 에 연결하지 못했다. */
    NOT_CONNECTED(BmcContactEffect.UNREACHED, null),

    /** BMC 가 답했지만 신원을 읽지 못했다. 인증 거절, 오류 응답, 시리얼이 빈 응답이다. */
    RESPONDED_WITHOUT_IDENTITY(BmcContactEffect.REACHED, "BMC 가 응답했지만 신원을 확인하지 못했습니다.");

    private final BmcContactEffect contactEffect;

    /** 시한이 지나 실패로 닫을 때 원장에 적을 사유. 연결하지 못한 경우는 찾아볼 수단에 따라 갈려 여기 두지 않는다. */
    private final String detail;

    /** 이 까닭의 사유 문장. 여기 문장이 없으면 연결하지 못한 쪽의 문장을 받는다. */
    public String detailOr(Supplier<String> notConnectedDetail) {
        return detail == null ? notConnectedDetail.get() : detail;
    }
}
