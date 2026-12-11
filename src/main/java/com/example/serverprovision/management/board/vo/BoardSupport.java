package com.example.serverprovision.management.board.vo;

import com.example.serverprovision.management.board.enums.BoardSupportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 메인보드 지원 상태와 그 상태를 마지막으로 바꾼 시각 · 사람(S23-2-3). 이력은 아직 요구가 없어 마지막 전이만 든다.
 * 새로 생긴 보드는 미검증이고 바꾼 사람이 없다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardSupport {

    @Enumerated(EnumType.STRING)
    @Column(name = "support_status", nullable = false, length = 16)
    private BoardSupportStatus status = BoardSupportStatus.UNVERIFIED;

    @Column(name = "support_changed_at")
    private LocalDateTime changedAt;

    @Column(name = "support_changed_by", length = 64)
    private String changedBy;

    private BoardSupport(BoardSupportStatus status, LocalDateTime changedAt, String changedBy) {
        this.status = status;
        this.changedAt = changedAt;
        this.changedBy = changedBy;
    }

    public static BoardSupport initial() {
        return new BoardSupport(BoardSupportStatus.UNVERIFIED, null, null);
    }

    public static BoardSupport changedTo(BoardSupportStatus status, String actor, LocalDateTime at) {
        return new BoardSupport(status, at, actor);
    }

    public boolean isSupported() {
        return status == BoardSupportStatus.SUPPORTED;
    }
}
