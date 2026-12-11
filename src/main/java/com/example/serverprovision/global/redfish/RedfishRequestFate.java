package com.example.serverprovision.global.redfish;

/**
 * 실패한 요청이 BMC 에 적용됐을 수 있는가.
 * 굽기처럼 다시 보내면 안 되는 요청을 보낸 쪽이 거절과 미수신을 가를 때 쓴다.
 */
public enum RedfishRequestFate {

    /** BMC 가 4xx 로 답했거나 아무것도 보내지 않았다. 요청은 적용되지 않았다. */
    NOT_APPLIED,

    /** 응답을 받지 못했거나 BMC 가 4xx 가 아닌 오류로 답했다. 요청이 적용됐는지 알 수 없다. */
    UNKNOWN
}
