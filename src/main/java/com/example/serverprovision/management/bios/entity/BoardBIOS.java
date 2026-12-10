package com.example.serverprovision.management.bios.entity;

import com.example.serverprovision.global.entity.LifecycleEntity;
import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalStatus;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.vo.BiosFirmwareApproval;
import com.example.serverprovision.management.board.entity.BoardModel;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 메인보드 모델에 귀속되는 BIOS "번들". 실제 파일들은 {@code treeRootPath} 가 가리키는 서버 디렉토리 하위에 전개된다.
 * <p>BIOS 업데이트는 단일 바이너리가 아니라 여러 파일이 한 세트를 이룬다 (RBU 이미지 · AFU 유틸리티 · .nsh 스크립트 · 서명 등).
 * 따라서 한 레코드 = 한 번들 = 한 디렉토리 트리이며, {@code entrypointRelativePath} 로 실행 파일 위치를 특정한다.</p>
 *
 * <h3>무결성 계층</h3>
 * <ul>
 *   <li>{@code manifestHash} : 트리 내 모든 파일(.provision.json 제외)의 (상대경로 || per-file SHA-256) 정렬 concat → SHA-256.</li>
 *   <li>{@code markerSignature} : 위 해시를 포함한 marker 컨텐츠를 서버 측 HMAC 키로 서명한 값.</li>
 *   <li>{@code .provision.json} 파일 자체는 트리 루트에 저장되며, 이 두 값을 담고 있다 — 엔티티와 중복이지만 파일시스템만 보고도 무결성 확인이 가능하게 하기 위함.</li>
 * </ul>
 *
 * <p>{@code (boardModel, version)} 범위의 유일성은 DB unique 가 아닌 Service 레벨 검증으로 강제 —
 * 휴지통 보기(soft delete) 에서 같은 version 이 살아있는 경우를 허용하기 위한 선택. 동일 (board, version) 재업로드는
 * 활성 레코드 있으면 409 거절 · soft-deleted 레코드만 있으면 해당 트리·marker 물리 삭제 후 신규 등록 진행.</p>
 *
 * <p>{@code entrypointRelativePath} 는 <b>실행 파일 자체만</b> 담는다 (예: {@code "f.nsh"}).
 * 실행 시 파라미터 등의 실행 로직은 향후 Execution 도메인(E 단계) 이 관장한다.</p>
 */
@Entity
@Table(name = "board_bios")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuperBuilder
public class BoardBIOS extends LifecycleEntity implements Markable {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	// HF26 — 보드 영구 삭제는 자식 잔존 검사 뒤에만 일어난다. DB 는 RESTRICT 로 안전망(ddl/HF26_board_integrity.sql)
	@JoinColumn(name = "board_model_id", nullable = false)
	private BoardModel boardModel;

	/**
	 * 업체/제품 계열명 등 관리자가 식별에 쓰는 레이블.
	 */
	@Column(name = "name", nullable = false, length = 128)
	private String name;

	/**
	 * BIOS 버전 문자열 (예: "2.03", "F13"). BoardModel 범위 유일성은 Service 가 검증.
	 */
	@Column(name = "version", nullable = false, length = 64)
	private String version;

	/**
	 * 버전 순위(E2-1-a) — 1 = 최신. 같은 보드의 BIOS 안에서 밀집 순위(1..n)이며, soft-delete 행도
	 * 순위 공간을 공유한다(복원 시 자리 보존). 벤더 표기 체계가 바뀌면(예: 2101 → A40) 문자열 비교로는
	 * "최신" 을 판정할 수 없으므로, 순서의 SSOT 는 문자열이 아니라 운영자가 목록에서 정하는 이 값이다.
	 * 등록 시 1위(기존 전부 +1), 조정은 자원 목록의 드래그, 소비는 목록 · 정의서 폼 select · resolve(E2-1-b).
	 */
	@Builder.Default
	@Column(name = "version_rank", nullable = false)
	private int versionRank = 0;

	/**
	 * 번들 트리 루트 절대경로. 이 경로 <em>하위</em> 에 전개된 파일들이 실제 BIOS 번들 내용.
	 */
	@Column(name = "tree_root_path", nullable = false, length = 1024)
	private String treeRootPath;

	/**
	 * 진입점의 {@code treeRootPath} 기준 상대경로. 예: {@code "f.nsh"}, {@code "subdir/update.nsh"}.
	 * 실행 파일 자체만 보관하며, 파라미터 · 호출 방식 등 실행 로직은 향후 Execution 도메인에서 관장.
	 */
	@Column(name = "entrypoint_relative_path", nullable = false, length = 512)
	private String entrypointRelativePath;

	/**
	 * 트리 내용 전체의 SHA-256 매니페스트 해시 (hex 64자). marker 와 대조해 무결성 확인.
	 */
	@Column(name = "manifest_hash", nullable = false, length = 64)
	private String manifestHash;

	/**
	 * marker 컨텐츠의 HMAC-SHA256 서명 (hex 64자). 외부 이식/변조 탐지.
	 * <p>등록 과정상 2-phase save 필요(저장 후 id 가 정해져야 signature 에 포함 가능)하여 nullable.
	 * Service 레벨에서 "활성 레코드는 반드시 signature 가 채워짐" 을 불변식으로 보장한다.</p>
	 */
	@Column(name = "marker_signature", length = 64)
	private String markerSignature;

	/**
	 * 마지막 무결성 검증 스냅샷. 목록 렌더 시 해시를 재계산하지 않고 최근 결과를 보여주기 위함.
	 */
	@Enumerated(EnumType.STRING)
	@Column(name = "last_integrity_status", nullable = false, length = 32)
	@Builder.Default
	private com.example.serverprovision.global.marker.IntegrityStatus lastIntegrityStatus =
			com.example.serverprovision.global.marker.IntegrityStatus.NOT_VERIFIED;

	/**
	 * 마지막 검증 수행 시각. 미검증 자원은 null.
	 */
	@Column(name = "last_verified_at")
	private Instant lastVerifiedAt;

	/**
	 * 트리 내 파일 개수 (marker 파일 제외). 목록 뷰 표시용.
	 */
	@Column(name = "file_count", nullable = false)
	private int fileCount;

	/**
	 * 트리 내 파일 총 바이트 (marker 파일 제외). 목록 뷰 표시용.
	 */
	@Column(name = "total_bytes", nullable = false)
	private long totalBytes;

	@Column(name = "description", length = 1024)
	private String description;

	/** 승인 상태. 새로 등록한 펌웨어는 미검증으로 생긴다. */
	@Embedded
	@Builder.Default
	private BiosFirmwareApproval approval = BiosFirmwareApproval.initial();

	// ---- 도메인 메서드 (lifecycle 메서드는 LifecycleEntity 가 처리) -------

	@Override
	protected Long resourceId() {
		return this.id;
	}

	@Override
	protected LifecycleEntity parentLifecycle() {
		return this.boardModel;   // R4-1 — 부모 메인보드 effective 를 상속
	}

	@Override
	protected String resourceLabel() {
		return "BIOS";
	}

	/**
	 * 메타데이터 수정. 트리·진입점·해시·서명은 여기서 변경하지 않는다 —
	 * 번들 교체는 soft delete 후 새 번들 업로드 흐름을 통해서만 가능.
	 */
	/** 순위 재부여(E2-1-a) — 재정렬 · 등록 shift · 영구삭제 재번호의 단일 변경 통로. */
	public void assignVersionRank(int versionRank) {
		this.versionRank = versionRank;
	}

	public void update(String name, String version, String description) {
		if (isApproved() && !this.version.equals(version)) {
			throw new ApprovedBiosLockedException();
		}
		this.name = name;
		this.version = version;
		this.description = description;
	}

	/** 승인한다. 전제 판정은 {@code BiosFirmwareApprovalPolicy} 가 먼저 하고 여기는 전이만 기록한다. */
	public void approve(String actor, LocalDateTime at) {
		this.approval = BiosFirmwareApproval.changedTo(BiosFirmwareApprovalStatus.APPROVED, actor, at);
	}

	public void revokeApproval(String actor, LocalDateTime at) {
		this.approval = BiosFirmwareApproval.changedTo(BiosFirmwareApprovalStatus.UNVERIFIED, actor, at);
	}

	public boolean isApproved() {
		return approval != null && approval.isApproved();
	}

	/** 굽기 목표와 정의서의 선택지가 될 수 있는가. 휴지통이 아니고 활성이고 승인된 펌웨어다. */
	public boolean isUsable() {
		return isUsableOnceApproved() && isApproved();
	}

	/** 승인만 되면 굽기 목표가 될 수 있는가. 승인 창이 승인 뒤의 굽기 목표를 미리 볼 때 쓴다. */
	public boolean isUsableOnceApproved() {
		return !isDeleted() && isEnabled();
	}

	/** 승인된 펌웨어는 버전과 자료를 바꿀 수 없다. 승인의 근거가 그 버전과 그 자료이기 때문이다. */
	public Optional<String> lockBlock() {
		return isApproved() ? Optional.of(BiosFirmwareApprovalBlock.LOCKED.message()) : Optional.empty();
	}

	/**
	 * marker 재발급 흐름에서 manifestHash · signature 만 갱신. Entity 경계 내부에서만 허용.
	 * 파일 내용이 변조된 상태에서 호출되면 그 상태가 "원본" 으로 굳어지므로 반드시 관리자 명시적 액션에서만 호출.
	 */
	@Override
	public void reissueMarker(String manifestHash, String markerSignature) {
		this.manifestHash = manifestHash;
		this.markerSignature = markerSignature;
	}

	/**
	 * S5-2 — typed-name 검증 + modal 표시 기준. BIOS 는 name 자체가 식별자.
	 */
	@Override
	public String displayName() {
		return name;
	}

	/**
	 * S5-2-3-1 — 휴지통 위계 시각화용 부모 노출.
	 */
	@Override
	public java.util.Optional<com.example.serverprovision.global.marker.Markable> getParentMarkable() {
		return java.util.Optional.ofNullable(boardModel);
	}

	public void recordIntegritySnapshot(
			com.example.serverprovision.global.marker.IntegrityStatus integrityStatus,
			Instant verifiedAt
	) {
		this.lastIntegrityStatus = integrityStatus;
		this.lastVerifiedAt = verifiedAt;
	}

	/**
	 * PATH_DRIFT 자동 적용 시 BoardBiosMarkableScanner 가 호출 — DB 의 treeRootPath 만 갱신.
	 */
	public void updateTreeRootPath(String treeRootPath) {
		this.treeRootPath = treeRootPath;
	}

	// ---- Markable 구현 -------------------------------------------------

	@Override
	public Long getResourceId() {
		return id;
	}

	@Override
	public ResourceType getResourceType() {
		return ResourceType.BIOS_BUNDLE;
	}

	@Override
	public Path getResourcePath() {
		return Path.of(treeRootPath);
	}
}
