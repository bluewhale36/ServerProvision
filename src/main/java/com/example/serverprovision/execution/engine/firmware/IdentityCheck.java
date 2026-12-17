package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.global.redfish.RedfishError;

/**
 * BMC 신원 확인의 결과와, 확인하지 못했을 때의 까닭.
 *
 * @param cause BMC 요청이 실패한 까닭의 화면 문장. 다음 요청도 같은 까닭으로 실패하는 오류일 때만 있고 그 밖에는 null 이다
 */
public record IdentityCheck(BmcIdentity identity, IdentityFailure failure, String cause) {

    /** 다른 장비가 답했을 때 원장에 적는 사유. 저장된 줄과 글자가 같아야 해 마침표가 없다. */
    public static final String MISMATCH_DETAIL = "응답한 장비의 보드 시리얼이 이 서버와 다릅니다";

    public static IdentityCheck matched() {
        return new IdentityCheck(BmcIdentity.MATCHED, IdentityFailure.NONE, null);
    }

    public static IdentityCheck mismatched() {
        return new IdentityCheck(BmcIdentity.MISMATCHED, IdentityFailure.NONE, null);
    }

    public static IdentityCheck unreachable(IdentityFailure failure) {
        return unreachable(failure, null);
    }

    /** 확인하지 못한 결과에 BMC 요청이 실패한 까닭의 화면 문장을 싣는다. */
    public static IdentityCheck unreachable(IdentityFailure failure, String cause) {
        return new IdentityCheck(BmcIdentity.UNREACHABLE, failure, cause);
    }

    /** 까닭을 모르는 결과를 감싼다. 닿지 못한 것은 연결 실패로 본다. */
    public static IdentityCheck of(BmcIdentity identity) {
        return new IdentityCheck(identity,
                identity == BmcIdentity.UNREACHABLE ? IdentityFailure.NOT_CONNECTED : IdentityFailure.NONE, null);
    }

    /** 이 확인이 BMC 접촉 기록에 남길 것. 맞았으면 닿은 것이고, 다른 장비가 답한 것은 이 서버의 BMC 접촉이 아니다. */
    public BmcContactEffect contactEffect() {
        return identity == BmcIdentity.MATCHED ? BmcContactEffect.REACHED : failure.getContactEffect();
    }

    /**
     * 운영자의 명령을 보내지 않은 까닭을 화면 문장으로 준다. 신원이 맞지 않은 모든 결과에 문장이 있다.
     * 명령을 보낼지는 이 문장이 아니라 {@link #identity()} 로 판정한다.
     */
    public String refusalReason() {
        return switch (identity) {
            case MATCHED -> throw new IllegalStateException("신원이 맞은 결과에는 거절 사유가 없다");
            case MISMATCHED -> MISMATCH_DETAIL + ".";
            case UNREACHABLE -> cause != null ? cause
                    : failure.detailOr(RedfishError.CONNECT_FAILED::getUserMessage);
        };
    }
}
