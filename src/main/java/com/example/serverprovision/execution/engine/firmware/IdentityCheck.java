package com.example.serverprovision.execution.engine.firmware;

/** BMC 신원 확인의 결과와, 확인하지 못했을 때의 까닭. */
public record IdentityCheck(BmcIdentity identity, IdentityFailure failure) {

    public static IdentityCheck matched() {
        return new IdentityCheck(BmcIdentity.MATCHED, IdentityFailure.NONE);
    }

    public static IdentityCheck mismatched() {
        return new IdentityCheck(BmcIdentity.MISMATCHED, IdentityFailure.NONE);
    }

    public static IdentityCheck unreachable(IdentityFailure failure) {
        return new IdentityCheck(BmcIdentity.UNREACHABLE, failure);
    }

    /** 까닭을 모르는 결과를 감싼다. 닿지 못한 것은 연결 실패로 본다. */
    public static IdentityCheck of(BmcIdentity identity) {
        return new IdentityCheck(identity,
                identity == BmcIdentity.UNREACHABLE ? IdentityFailure.NOT_CONNECTED : IdentityFailure.NONE);
    }

    /** 이 확인이 BMC 접촉 기록에 남길 것. 맞았으면 닿은 것이고, 다른 장비가 답한 것은 이 서버의 BMC 접촉이 아니다. */
    public BmcContactEffect contactEffect() {
        return identity == BmcIdentity.MATCHED ? BmcContactEffect.REACHED : failure.getContactEffect();
    }
}
