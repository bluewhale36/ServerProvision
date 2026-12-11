package com.example.serverprovision.execution.collection.entity;

import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure.Aftermath;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.global.entity.BaseTimeEntity;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * BIOS 자료 수집 한 건. 관리자가 개시하지 않은 서버에 BIOS 펌웨어를 굽는 실행의 기록이다.
 * 서버의 프로비저닝 기록과 따로 둔다. 같은 곳에 적으면 뒤의 프로비저닝이 이 굽기를 자기 것으로 읽는다.
 * 진행 중인 행만 {@code activeServerId} 와 {@code activeBiosId} 를 갖고 두 열에 유일 색인이 있어,
 * 한 서버와 한 펌웨어에 진행 중인 수집이 하나만 있게 된다.
 */
@Entity
@Table(name = "bios_collection", uniqueConstraints = {
        @UniqueConstraint(name = "uk_bios_collection_active_server", columnNames = "active_server_id"),
        @UniqueConstraint(name = "uk_bios_collection_active_bios", columnNames = "active_bios_id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosCollection extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "guest_server_id", nullable = false)
    private GuestServer guestServer;

    /** 구운 펌웨어. 펌웨어가 영구 삭제되면 비고 이름과 버전만 남는다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    @JoinColumn(name = "bios_id")
    private BoardBIOS bios;

    @Column(name = "firmware_name", nullable = false)
    private String firmwareName;

    /** 시작할 때의 펌웨어 버전. 구운 뒤 BMC 에서 읽은 버전을 이 값과 견준다. */
    @Column(name = "target_version", nullable = false, length = 64)
    private String targetVersion;

    @Column(name = "requested_by", length = 64)
    private String requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 24)
    private BiosCollectionStage stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 16)
    private BiosCollectionOutcome outcome;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure", length = 40)
    private BiosCollectionFailure failure;

    @Column(name = "failure_detail", length = 500)
    private String failureDetail;

    @Column(name = "flash_task_path")
    private String flashTaskPath;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "powered_off_at")
    private LocalDateTime poweredOffAt;

    @Column(name = "flash_started_at")
    private LocalDateTime flashStartedAt;

    @Column(name = "flash_finished_at")
    private LocalDateTime flashFinishedAt;

    @Column(name = "powered_on_at")
    private LocalDateTime poweredOnAt;

    /** 지금 단계의 시한을 재는 기점. 단계가 바뀌거나 재시도할 때 새로 잡는다. */
    @Column(name = "wait_since", nullable = false)
    private LocalDateTime waitSince;

    @Column(name = "verified_version", length = 64)
    private String verifiedVersion;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "active_server_id")
    private UUID activeServerId;

    @Column(name = "active_bios_id")
    private Long activeBiosId;

    @Version
    private Long version;

    /** 수집을 요청된 상태로 연다. */
    public static BiosCollection request(GuestServer server, BoardBIOS bios, String requestedBy, LocalDateTime now) {
        BiosCollection collection = new BiosCollection();
        collection.guestServer = server;
        collection.bios = bios;
        collection.firmwareName = bios.getName();
        collection.targetVersion = bios.getVersion();
        collection.requestedBy = requestedBy;
        collection.stage = BiosCollectionStage.REQUESTED;
        collection.outcome = BiosCollectionOutcome.RUNNING;
        collection.startedAt = now;
        collection.waitSince = now;
        collection.activeServerId = server.getId();
        collection.activeBiosId = bios.getId();
        return collection;
    }

    public boolean isRunning() {
        return outcome == BiosCollectionOutcome.RUNNING;
    }

    /** 굽는 도중에 실패해 서버의 할당, 개시, 새 수집을 막아야 하는가. */
    public boolean isLockedFailure() {
        return outcome == BiosCollectionOutcome.FAILED && failure.getAftermath() == Aftermath.LOCKED;
    }

    public boolean isNeedsReview() {
        return outcome == BiosCollectionOutcome.NEEDS_REVIEW;
    }

    /** 굽지 않고 자료 받기부터 다시 할 수 있는가. '확인 필요' 도 다시 받아 견줄 수 있다. */
    public boolean isRetryable() {
        return isNeedsReview() || (outcome == BiosCollectionOutcome.FAILED && failure.getAftermath() == Aftermath.RETRYABLE);
    }

    public void markPoweredOff(LocalDateTime now) {
        requireStage(BiosCollectionStage.REQUESTED);
        this.poweredOffAt = now;
        moveTo(BiosCollectionStage.POWERED_OFF, now);
    }

    public void markFlashStarted(LocalDateTime now) {
        requireStage(BiosCollectionStage.POWERED_OFF);
        this.flashStartedAt = now;
        moveTo(BiosCollectionStage.FLASHING, now);
    }

    /** 굽는 중이고 작업 경로가 아직 없을 때만 적는다. 적었으면 참이다. */
    public boolean assignFlashTask(String taskPath) {
        if (!isRunning() || stage != BiosCollectionStage.FLASHING || flashTaskPath != null) {
            return false;
        }
        this.flashTaskPath = taskPath;
        return true;
    }

    public void markFlashFinished(LocalDateTime now) {
        requireStage(BiosCollectionStage.FLASHING);
        this.flashFinishedAt = now;
        moveTo(BiosCollectionStage.FLASHED, now);
    }

    /** 전원이 켜진 것을 확인하고 서버가 돌아오기를 기다린다. 시한의 기점은 굽기를 마친 때 그대로 둔다. */
    public void markAwaitingReturn(LocalDateTime poweredOnAt) {
        requireStage(BiosCollectionStage.FLASHED);
        this.poweredOnAt = poweredOnAt;
        this.stage = BiosCollectionStage.AWAITING_RETURN;
    }

    public void markVerified(String readVersion, LocalDateTime now) {
        requireStage(BiosCollectionStage.AWAITING_RETURN);
        this.verifiedVersion = readVersion;
        moveTo(BiosCollectionStage.VERIFIED, now);
    }

    /** 받은 자료 둘을 저장했다. 수집을 성공으로 닫는다. */
    public void markStored(LocalDateTime now) {
        requireStage(BiosCollectionStage.VERIFIED);
        this.stage = BiosCollectionStage.STORED;
        close(BiosCollectionOutcome.SUCCEEDED, now);
    }

    /** 닫힌 까닭을 화면에 보일 문장. 머리 문장에 상세를 이어 붙인다. 성공했거나 진행 중이면 비어 있다. */
    public Optional<String> closedSentence() {
        return closedMessage().map(message -> failureDetail == null ? message : message + " " + failureDetail);
    }

    private Optional<String> closedMessage() {
        if (isNeedsReview()) {
            return Optional.of(BiosCollectionOutcome.REVIEW_MESSAGE);
        }
        return outcome == BiosCollectionOutcome.FAILED ? Optional.of(failure.getMessage()) : Optional.empty();
    }

    /** 받은 자료가 승인된 자료와 달라 바꾸지 않고 닫는다. 상세에 무엇이 다른지를 적는다. */
    public void closeForReview(String difference, LocalDateTime now) {
        requireStage(BiosCollectionStage.VERIFIED);
        this.failureDetail = difference;
        close(BiosCollectionOutcome.NEEDS_REVIEW, now);
    }

    /** 굽지 않고 그만둔다. 꺼 둔 전원을 되돌린 뒤 {@link #closeAborted} 로 닫는다. */
    public void abort(BiosCollectionFailure failure, String detail, LocalDateTime now) {
        requireRunning();
        this.failure = failure;
        this.failureDetail = detail;
        moveTo(BiosCollectionStage.ABORTING, now);
    }

    public void closeAborted(String detail, LocalDateTime now) {
        requireStage(BiosCollectionStage.ABORTING);
        if (detail != null) {
            this.failureDetail = detail;
        }
        close(BiosCollectionOutcome.FAILED, now);
    }

    public void fail(BiosCollectionFailure failure, String detail, LocalDateTime now) {
        requireRunning();
        this.failure = failure;
        this.failureDetail = detail;
        close(BiosCollectionOutcome.FAILED, now);
    }

    /** 재시도할 수 있는 수집을 닫힌 까닭의 단계로 다시 연다. 굽기는 끝났으므로 어느 경우든 다시 굽지 않는다. */
    public void reopenForRetry(LocalDateTime now) {
        if (!isRetryable()) {
            throw new IllegalStateException("재시도할 수 없는 수집입니다. id=" + id);
        }
        BiosCollectionStage reopened = isNeedsReview() ? stage : failure.getRetryStage();
        this.failure = null;
        this.failureDetail = null;
        this.finishedAt = null;
        this.outcome = BiosCollectionOutcome.RUNNING;
        this.retryCount++;
        this.activeServerId = guestServer.getId();
        this.activeBiosId = bios == null ? null : bios.getId();
        moveTo(reopened, now);
    }

    private void moveTo(BiosCollectionStage next, LocalDateTime now) {
        this.stage = next;
        this.waitSince = now;
    }

    private void close(BiosCollectionOutcome result, LocalDateTime now) {
        this.outcome = result;
        this.finishedAt = now;
        this.activeServerId = null;
        this.activeBiosId = null;
    }

    private void requireRunning() {
        if (!isRunning()) {
            throw new IllegalStateException("이미 끝난 수집입니다. id=" + id);
        }
    }

    private void requireStage(BiosCollectionStage expected) {
        requireRunning();
        if (stage != expected) {
            throw new IllegalStateException("수집의 단계가 " + expected + " 가 아닙니다. id=" + id + ", stage=" + stage);
        }
    }
}
