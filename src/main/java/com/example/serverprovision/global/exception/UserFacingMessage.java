package com.example.serverprovision.global.exception;

import org.springframework.dao.OptimisticLockingFailureException;

import java.util.regex.Pattern;

/**
 * 화면으로 나가는 오류 문장 다듬기(S22-3). 예외 문장 끝에 붙는 내부 식별자({@code id=…}, {@code guestId=…},
 * {@code definitionId=…})는 로그에서 원인을 찾는 데 쓰이지만 운영자에게는 뜻이 없다. 예외 원문은 로그가 그대로
 * 남기고, 응답 경계에서만 걷어낸다 — 예외 72 곳을 낱낱이 고치면 로그의 식별자까지 잃는다.
 */
public final class UserFacingMessage {

    private static final Pattern INTERNAL_ID =
            Pattern.compile("[,(]?\\s*\\b(?:id|guestId|guestServerId|definitionId|groupId)=[\\w\\-]+\\)?");

    /** 같은 행을 둘이 겹쳐 고쳤을 때의 안내. 화면의 409 와 배경 작업의 실패 사유가 같은 문장을 쓴다. */
    public static final String CONCURRENT_MODIFICATION =
            "다른 작업이 같은 항목을 동시에 수정했습니다. 페이지를 새로 고친 뒤 다시 시도해야 합니다.";

    private UserFacingMessage() {
    }

    /**
     * 예외를 화면에 보일 사유로 바꾼다. 겹친 수정이면 예외 원문 대신 {@link #CONCURRENT_MODIFICATION} 을 준다.
     * 그 원문은 영어이고 클래스 이름이 들어 있다. 그 밖의 예외는 그 예외의 문장 그대로다.
     */
    public static String reasonOf(Exception cause) {
        boolean overlapped = cause instanceof OptimisticLockingFailureException;
        return overlapped ? CONCURRENT_MODIFICATION : cause.getMessage();
    }

    /** 배경 작업이 예외로 끝났을 때 작업에 적을 사유. 머리말 뒤에 {@link #reasonOf} 를 붙인다. */
    public static String jobFailure(String prefix, Exception cause) {
        return prefix + reasonOf(cause);
    }

    public static String withoutInternalIds(String message) {
        if (message == null) {
            return null;
        }
        return punctuate(INTERNAL_ID.matcher(message).replaceAll("").strip());
    }

    /** "X하십시오", "X하세요", "X해 주세요": 하다 동사의 요청형. 평서형 "X해야 합니다" 로 바꾼다. */
    private static final Pattern HADA_REQUEST =
            Pattern.compile("([가-힣]+)(?:하십시오|하세요|해 ?주세요)");

    /** 문장 끝에 마침표가 없으면 붙인다. 원장에 문장으로 적는 사유가 마침표 없이 나가지 않게 한다. */
    public static String sentence(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String trimmed = text.strip();
        return trimmed.endsWith(".") ? trimmed : trimmed + ".";
    }

    /**
     * 화면 문구 표기 규칙(DESIGN.md 7절). 엔진, 예외 문장은 출처가 넓고 원장에 저장된 옛 문장도 있어, 화면으로 나가는
     * 경계에서 대시는 콜론으로, 가운뎃점은 쉼표로, 하다 동사의 요청형은 평서형으로 바꾼다. 출처는 따로 고친다.
     */
    public static String punctuate(String text) {
        if (text == null) {
            return null;
        }
        String marks = text.replace(" — ", ": ").replace("—", ": ").replace(" · ", ", ").replace("·", ", ");
        return HADA_REQUEST.matcher(marks).replaceAll("$1해야 합니다");
    }
}
