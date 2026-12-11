package com.example.serverprovision.provisioning.biossetting.vo;

import com.example.serverprovision.provisioning.biossetting.enums.BiosVersionViolation;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * BMC 가 보고하는 BIOS 버전 표기(예: F44, S23-2-1). BIOS 자료의 키이고 BIOS 펌웨어({@code BoardBIOS.version})과 같은 표기라
 * 문자열 그대로 대조한다. 생성자는 BMC 가 보고한 값도 받아야 해서 비어 있지 않음과 길이만 본다. 관리자 입력은
 * {@link #parseInput} 이 허용 문자까지 본다(업로드 오타 차단).
 */
public record BiosVersion(String value) {

    public static final int MAX_LENGTH = 64;
    private static final Pattern INPUT = Pattern.compile("^[A-Za-z0-9._-]{1," + MAX_LENGTH + "}$");

    public BiosVersion {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("BIOS 버전이 비어 있습니다.");
        }
        value = value.trim();
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("BIOS 버전이 " + MAX_LENGTH + " 자를 넘습니다: " + value);
        }
    }

    public static BiosVersion of(String raw) {
        return new BiosVersion(raw);
    }

    /** 관리자 입력의 위반. 업로드 폼의 필드 오류와 서버 판정이 이 하나를 쓴다. */
    public static Optional<BiosVersionViolation> violationOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.of(BiosVersionViolation.BLANK);
        }
        return INPUT.matcher(raw.trim()).matches() ? Optional.empty() : Optional.of(BiosVersionViolation.NOT_ALLOWED);
    }

    /** 위반이 없음을 확인한 관리자 입력. 위반이면 {@link IllegalArgumentException}. */
    public static BiosVersion parseInput(String raw) {
        violationOf(raw).ifPresent(v -> {
            throw new IllegalArgumentException(v.message());
        });
        return new BiosVersion(raw);
    }

    /** BIOS 펌웨어처럼 아직 문자열로 버전을 든 곳과 대조한다. */
    public boolean matches(String other) {
        return other != null && value.equals(other.trim());
    }

    @Override
    public String toString() {
        return value;
    }
}
