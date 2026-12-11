package com.example.serverprovision.management.board.entity;

import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.board.enums.BoardSupportStatus;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.vo.BoardSupport;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.LocalDateTime;

/**
 * 메인보드 모델 — (Vendor, model) 조합의 유일한 논리적 단위.
 *
 * <p>MK2 — {@link LifecycleEntity} 상속으로 lifecycle 4 boolean (is_enabled / is_deprecated /
 * is_deleted / deprecated_at) + audit + 가드 로직을 super 가 보유한다. 본 엔티티는 BoardModel 고유
 * 필드(vendor / modelName / description) 만 책임진다. 활성 자식(BIOS / BMC) 동반 soft-delete 정책은
 * 도메인 cascade 가 다르므로 Service 레이어가 처리한다 (super 의 {@code softDelete} override 하지 않음).</p>
 */
@Entity
// HF26 — (제조사, 모델명) 이 메인보드의 정체다. 제조사가 다르면 같은 모델명을 허용하고, 휴지통 행도 정체를 점유한다
// (같은 모델은 새로 등록하지 않고 복구한다). PXE 등록의 단건 조회가 이 유일성에 기댄다.
@Table(name = "board_model",
		uniqueConstraints = @UniqueConstraint(name = "uk_board_model_vendor_model_name", columnNames = {"vendor", "model_name"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuperBuilder
public class BoardModel extends LifecycleEntity implements Markable {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(name = "vendor", nullable = false, length = 32)
	private Vendor vendor;

	@Column(name = "model_name", nullable = false, length = 128)
	private String modelName;

	@Column(name = "description", length = 1024)
	private String description;

	/** 지원 상태(S23-2-3). 새 보드는 미검증으로 생긴다. */
	@Embedded
	@Builder.Default
	private BoardSupport support = BoardSupport.initial();

	// ---- LifecycleEntity 가드 메시지용 -----------------------------------

	@Override
	protected Long resourceId() {
		return this.id;
	}

	@Override
	protected LifecycleEntity parentLifecycle() {
		return null;   // R4-1 — 루트(부모 없음) → effective = own
	}

	@Override
	protected String resourceLabel() {
		return "메인보드 모델";
	}

	// ---- 도메인 메서드 -------------------------------------------------

	public void update(String modelName, String description) {
		this.modelName = modelName;
		this.description = description;
	}

	/** 지원으로 승인한다. 전제 판정은 {@code BoardSupportPolicy} 가 먼저 하고 여기는 전이만 기록한다. */
	public void approveSupport(String actor, LocalDateTime at) {
		this.support = BoardSupport.changedTo(BoardSupportStatus.SUPPORTED, actor, at);
	}

	/** 미검증으로 되돌린다. */
	public void revokeSupport(String actor, LocalDateTime at) {
		this.support = BoardSupport.changedTo(BoardSupportStatus.UNVERIFIED, actor, at);
	}

	public boolean isSupported() {
		return support != null && support.isSupported();
	}


	// ==== Markable 구현 (메타 자원) ===================================
	// BoardModel 도 디렉토리/파일 없는 메타데이터 — 휴지통 노출용으로 ResourceType / lifecycle 만 제공.

	@Override
	public Long getResourceId() {
		return this.id;
	}

	@Override
	public ResourceType getResourceType() {
		return ResourceType.BOARD_MODEL;
	}

	@Override
	public java.nio.file.Path getResourcePath() {
		return null;
	}

	@Override
	public String getManifestHash() {
		return null;
	}

	@Override
	public String getMarkerSignature() {
		return null;
	}

	@Override
	public void reissueMarker(String manifestHash, String markerSignature) {
		// 메타 자원 — no-op.
	}

	/**
	 * S5-2 — typed-name 검증 + modal 표시 기준 자원명.
	 */
	@Override
	public String displayName() {
		return vendor.getDisplayName() + " " + modelName;
	}
}
