package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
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
 * BIOS 속성 JSON 전문. BIOS 펌웨어 하나에 한 행이다.
 * 출처(채집, 업로드, 이관)와 그 밖의 공통 사실은 {@link BiosMaterialRow} 가 든다.
 */
@Entity
@Table(name = "bios_registry_snapshot",
        uniqueConstraints = @UniqueConstraint(name = "uk_bios_registry_snapshot_bios", columnNames = "board_bios_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosRegistrySnapshot extends BiosMaterialRow {

    @Column(name = "attribute_count", nullable = false, updatable = false)
    private int attributeCount;

    @Column(name = "registry_json", nullable = false, columnDefinition = "longtext", updatable = false)
    private String registryJson;

    private BiosRegistrySnapshot(BoardBIOS boardBios, BiosVersion biosVersion, LocalDateTime capturedAt,
                                 IpAddressVO sourceBmcIp, UUID guestServerId) {
        super(boardBios, biosVersion, capturedAt, sourceBmcIp, guestServerId);
    }

    private BiosRegistrySnapshot(BoardBIOS boardBios, LocalDateTime uploadedAt, String uploadedBy) {
        super(boardBios, uploadedAt, uploadedBy);
    }

    public static BiosRegistrySnapshot captured(BoardBIOS boardBios, BiosVersion biosVersion, LocalDateTime capturedAt,
                                                IpAddressVO sourceBmcIp, UUID guestServerId,
                                                int attributeCount, String registryJson) {
        return new BiosRegistrySnapshot(boardBios, biosVersion, capturedAt, sourceBmcIp, guestServerId)
                .withBody(attributeCount, registryJson);
    }

    public static BiosRegistrySnapshot uploaded(BoardBIOS boardBios, LocalDateTime uploadedAt,
                                                String uploadedBy, int attributeCount, String registryJson) {
        return new BiosRegistrySnapshot(boardBios, uploadedAt, uploadedBy)
                .withBody(attributeCount, registryJson);
    }

    private BiosRegistrySnapshot withBody(int attributeCount, String registryJson) {
        this.attributeCount = attributeCount;
        this.registryJson = registryJson;
        return this;
    }
}
