package com.example.serverprovision.management.bios.vo;

import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * BIOS 펌웨어의 승인 상태와 그 상태를 마지막으로 바꾼 시각, 사람. 마지막 전이만 든다.
 * 새로 등록한 펌웨어는 미검증이고 바꾼 사람이 없다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosFirmwareApproval {

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 16)
    private BiosFirmwareApprovalStatus status = BiosFirmwareApprovalStatus.UNVERIFIED;

    @Column(name = "approval_changed_at")
    private LocalDateTime changedAt;

    @Column(name = "approval_changed_by", length = 64)
    private String changedBy;

    private BiosFirmwareApproval(BiosFirmwareApprovalStatus status, LocalDateTime changedAt, String changedBy) {
        this.status = status;
        this.changedAt = changedAt;
        this.changedBy = changedBy;
    }

    public static BiosFirmwareApproval initial() {
        return new BiosFirmwareApproval(BiosFirmwareApprovalStatus.UNVERIFIED, null, null);
    }

    public static BiosFirmwareApproval changedTo(BiosFirmwareApprovalStatus status, String actor, LocalDateTime at) {
        return new BiosFirmwareApproval(status, at, actor);
    }

    public boolean isApproved() {
        return status == BiosFirmwareApprovalStatus.APPROVED;
    }
}
