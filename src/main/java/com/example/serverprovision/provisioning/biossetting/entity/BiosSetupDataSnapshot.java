package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * AMI SetupData XML(BIOS 셋업 메뉴 골격) 한 벌(S23-2-1) — 키는 (보드, BIOS 버전). 원본 바이트를 그대로 두는 이유는 파일이
 * UTF-16LE BOM 이고 선언은 UTF-8 이라, 파서가 BOM 으로 인코딩을 판별해야 하기 때문이다. 공통 사실은 {@link BiosMaterialRow} 가 든다.
 */
@Entity
@Table(name = "bios_setup_data_snapshot",
        uniqueConstraints = @UniqueConstraint(name = "uk_bios_setup_data_snapshot_board_version",
                columnNames = {"board_model_id", "bios_version"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosSetupDataSnapshot extends BiosMaterialRow {

    @Column(name = "file_name", length = 255, updatable = false)
    private String fileName;

    @Column(name = "page_count", nullable = false, updatable = false)
    private int pageCount;

    @Column(name = "content_sha256", nullable = false, columnDefinition = "char(64)", updatable = false)
    private String contentSha256;

    @Basic(fetch = FetchType.LAZY)
    @Column(name = "content", nullable = false, columnDefinition = "longblob", updatable = false)
    private byte[] content;

    private BiosSetupDataSnapshot(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime capturedAt,
                                  IpAddressVO sourceBmcIp, UUID guestServerId) {
        super(boardModel, biosVersion, capturedAt, sourceBmcIp, guestServerId);
    }

    private BiosSetupDataSnapshot(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime uploadedAt, String uploadedBy) {
        super(boardModel, biosVersion, uploadedAt, uploadedBy);
    }

    public static BiosSetupDataSnapshot captured(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime capturedAt,
                                                 IpAddressVO sourceBmcIp, UUID guestServerId,
                                                 int pageCount, String contentSha256, byte[] content) {
        return new BiosSetupDataSnapshot(boardModel, biosVersion, capturedAt, sourceBmcIp, guestServerId)
                .withBody(null, pageCount, contentSha256, content);
    }

    public static BiosSetupDataSnapshot uploaded(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime uploadedAt,
                                                 String uploadedBy, String fileName,
                                                 int pageCount, String contentSha256, byte[] content) {
        return new BiosSetupDataSnapshot(boardModel, biosVersion, uploadedAt, uploadedBy)
                .withBody(fileName, pageCount, contentSha256, content);
    }

    private BiosSetupDataSnapshot withBody(String fileName, int pageCount, String contentSha256, byte[] content) {
        this.fileName = fileName;
        this.pageCount = pageCount;
        this.contentSha256 = contentSha256;
        this.content = content.clone();
        return this;
    }

    public byte[] getContent() {
        return content.clone();
    }
}
