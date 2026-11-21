package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * BIOS 속성 레지스트리 전문(E3-3, S23-2-1) — 키는 (보드, BIOS 버전). 같은 버전의 레지스트리는 불변이라 버전당 한 행이다.
 * BMC 채집본과 관리자 업로드본을 출처로 가르고, 공통 사실은 {@link BiosMaterialRow} 가 든다.
 */
@Entity
@Table(name = "bios_registry_snapshot",
        uniqueConstraints = @UniqueConstraint(name = "uk_bios_registry_snapshot_board_version",
                columnNames = {"board_model_id", "bios_version"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosRegistrySnapshot extends BiosMaterialRow {

    @Column(name = "attribute_count", nullable = false, updatable = false)
    private int attributeCount;

    @Column(name = "registry_json", nullable = false, columnDefinition = "longtext", updatable = false)
    private String registryJson;

    private BiosRegistrySnapshot(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime capturedAt,
                                 IpAddressVO sourceBmcIp, UUID guestServerId) {
        super(boardModel, biosVersion, capturedAt, sourceBmcIp, guestServerId);
    }

    private BiosRegistrySnapshot(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime uploadedAt, String uploadedBy) {
        super(boardModel, biosVersion, uploadedAt, uploadedBy);
    }

    public static BiosRegistrySnapshot captured(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime capturedAt,
                                                IpAddressVO sourceBmcIp, UUID guestServerId,
                                                int attributeCount, String registryJson) {
        return new BiosRegistrySnapshot(boardModel, biosVersion, capturedAt, sourceBmcIp, guestServerId)
                .withBody(attributeCount, registryJson);
    }

    public static BiosRegistrySnapshot uploaded(BoardModel boardModel, BiosVersion biosVersion, LocalDateTime uploadedAt,
                                                String uploadedBy, int attributeCount, String registryJson) {
        return new BiosRegistrySnapshot(boardModel, biosVersion, uploadedAt, uploadedBy)
                .withBody(attributeCount, registryJson);
    }

    private BiosRegistrySnapshot withBody(int attributeCount, String registryJson) {
        this.attributeCount = attributeCount;
        this.registryJson = registryJson;
        return this;
    }
}
