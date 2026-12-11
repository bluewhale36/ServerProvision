package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.execution.converter.IpAddressConverter;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.global.entity.BaseTimeEntity;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * BIOS 자료 한 벌의 공통 사실. 주인은 BIOS 펌웨어 하나이고, 출처와 받은 곳, 올린 사람, 받은 때를 든다.
 * 속성 JSON 과 메뉴 XML 이 같은 모양이라 여기 둔다. 행은 불변이고 바꿀 때는 지우고 새로 넣는다.
 */
@MappedSuperclass
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class BiosMaterialRow extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "board_bios_id", nullable = false, updatable = false)
    private BoardBIOS boardBios;

    /** 받을 때의 BIOS 버전 기록. 손으로 올린 자료는 그때 펌웨어에 적힌 버전이다. */

    @Convert(converter = BiosVersionConverter.class)
    @Column(name = "bios_version", nullable = false, length = 64, updatable = false)
    private BiosVersion biosVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 16, updatable = false)
    private BiosMaterialOrigin origin;

    /** 채집 시각 또는 업로드 시각. */
    @Column(name = "captured_at", nullable = false, updatable = false)
    private LocalDateTime capturedAt;

    @Convert(converter = IpAddressConverter.class)
    @Column(name = "source_bmc_ip", length = 15, updatable = false)
    private IpAddressVO sourceBmcIp;

    /** 채집 당시의 게스트 — 소프트 참조(회수 · 삭제와 무관하게 사실로 남는다). */
    @Column(name = "guest_server_id", updatable = false)
    private UUID guestServerId;

    @Column(name = "uploaded_by", length = 64, updatable = false)
    private String uploadedBy;

    protected BiosMaterialRow(BoardBIOS boardBios, BiosVersion biosVersion, LocalDateTime capturedAt,
                              IpAddressVO sourceBmcIp, UUID guestServerId) {
        this(boardBios, biosVersion, BiosMaterialOrigin.CAPTURED, capturedAt);
        this.sourceBmcIp = sourceBmcIp;
        this.guestServerId = guestServerId;
    }

    protected BiosMaterialRow(BoardBIOS boardBios, LocalDateTime uploadedAt, String uploadedBy) {
        this(boardBios, BiosVersion.of(boardBios.getVersion()), BiosMaterialOrigin.UPLOADED, uploadedAt);
        this.uploadedBy = uploadedBy;
    }

    private BiosMaterialRow(BoardBIOS boardBios, BiosVersion biosVersion, BiosMaterialOrigin origin, LocalDateTime at) {
        this.boardBios = boardBios;
        this.biosVersion = biosVersion;
        this.origin = origin;
        this.capturedAt = at;
    }

    /** 배지의 출처 부분 — 출처 상수가 만든다. */
    public String originBadge() {
        return origin.badge(capturedAt, sourceBmcIp == null ? null : sourceBmcIp.value());
    }
}
