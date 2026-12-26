package com.example.serverprovision.execution.asset.spi;

import com.example.serverprovision.global.marker.IntegrityStatus;

/**
 * 파일 봉인(sidecar/in-tree {@code .provision.json} 마커) 기반 영역의 슬롯 판정. 진단 자산 영역이 이 판정을
 * 쓰며, 부재·미봉인·서명무효·변조·원본을 하나의 사다리로 표현한다.
 *
 * <p><b>정합성(불가침)</b>: {@link #MARKER_MISSING}·{@link #SIGNATURE_INVALID}·{@link #TAMPERED}·{@link #ORIGINAL}
 * 의 {@code label()}·{@code badgeClass()} 는 기존 {@code IntegrityStatus.getDisplayMessage()} 와
 * {@code IntegrityStatusView.badgeClass()} 가 내던 문자열과 <b>정확히 동일</b>하다 — E1-I-1/2 의 진단 자산
 * 테스트가 이 문자열을 단언하므로, 이 enum 이 그 매핑을 그대로 승계해야 회귀가 나지 않는다. 표시 문구는
 * {@code IntegrityStatus} 에서 가져와(S22-4) 문구를 고칠 때 한 곳만 바꾸면 된다. 배지 색은 여전히 함께 옮긴다.</p>
 */
public enum SealedFileCondition implements AssetCondition {

    /** 영역 서빙 비활성 — 자산 위치를 알 수 없어 조회 불가. 기존 offSlot 과 동일 표현. */
    NOT_CONFIGURED("서빙 비활성", "n-badge-gray"),

    /** 자산 본체 부재 — 봉인/검증 대상이 없음. */
    MISSING("자산 미배치", "n-badge-gray"),

    /** 자산은 있으나 앱이 읽지 못함(권한, 디스크 오류). 해시를 계산할 수 없어 봉인도 검증도 못 한다. */
    UNREADABLE("읽기 실패", "n-badge-red"),

    /** 마커 파일 자체가 없음 — 기준선 미설정, 봉인 유도. */
    MARKER_MISSING(IntegrityStatus.MARKER_MISSING.getDisplayMessage(), "n-badge-gray"),

    /** 마커 서명 재계산 불일치(변조·키 불일치) 또는 마커 파싱 불가(손상). */
    SIGNATURE_INVALID(IntegrityStatus.SIGNATURE_INVALID.getDisplayMessage(), "n-badge-orange"),

    /** 봉인 이후 자산 바이트가 바뀜 — 해시 불일치. */
    TAMPERED(IntegrityStatus.TAMPERED.getDisplayMessage(), "n-badge-red"),

    /** 마커 존재 + 서명 유효 + 해시 일치 — 유일한 healthy 상태. */
    ORIGINAL(IntegrityStatus.ORIGINAL.getDisplayMessage(), "n-badge-green");

    private final String label;
    private final String badgeClass;

    SealedFileCondition(String label, String badgeClass) {
        this.label = label;
        this.badgeClass = badgeClass;
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public String badgeClass() {
        return badgeClass;
    }

    @Override
    public boolean healthy() {
        return this == ORIGINAL;
    }
}
