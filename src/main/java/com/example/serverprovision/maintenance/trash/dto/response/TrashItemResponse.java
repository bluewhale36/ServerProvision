package com.example.serverprovision.maintenance.trash.dto.response;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.RestoreBlockReason;

import java.time.Instant;

/**
 * 휴지통 화면의 자원 한 건.
 *
 * @param resourceType       자원 도메인 (OS_ISO / BIOS_BUNDLE / BMC_FIRMWARE / SUBPROGRAM 등 — Board 는 자체 trash 미적용 검토 필요)
 * @param resourceId         자원 PK
 * @param displayName        사용자 가시 이름 (예: ISO 의 OS이름 + 버전 + 파일명)
 * @param originalPath       soft-delete 직전의 원래 경로 (DB.iso_path 등)
 * @param trashedPath        현재 trash 내 절대 경로 (ghost 인 경우 null)
 * @param trashedAt          soft-delete 시각 (ghost 인 경우 null)
 * @param expiresAt          TTL 만료 시각 (trashedAt + 30일 default. 자원별 연장 시 갱신. ghost 인 경우 null)
 * @param ttlWarning         TTL 7일 이내 / 1일 이내일 때 UI 강조용 boolean. ghost 는 항상 false
 * @param ghost              MK3-1 — DB row 는 소프트삭제 상태이지만 FS 자원도 trash 도 없는 dead row.
 *                           true 면 UI 가 "복구 불가" 배지 + 정리 액션만 활성화. 복원 / +30일 연장 비활성.
 * @param childPreview       S5-2+ — 자식 있는 메타 자원 (OS_IMAGE / BOARD_MODEL) 의 cascade preview.
 *                           soft-deleted 자식 자원 이름들을 ' · ' 로 join. 자식 없거나 파일 자원이면 null.
 *                           null 이면 cascade 라디오 자체 노출 안 함.
 * @param typedName          S5-2 — 영구삭제 typed-name 검증 기준 자원명 ({@code Markable.displayName()}).
 *                           5 list page 와 동일 합성식 사용 — 두 진입점 일관성 보장.
 * @param parentResourceType S5-2-3-1 — 자식 자원의 부모 종류 (없으면 null). 휴지통 위계 시각화용.
 * @param parentResourceId   S5-2-3-1 — 자식 자원의 부모 PK (없으면 null).
 * @param parentDisplayName  S5-2-3-1 — 자식 자원의 부모 displayName (없으면 null). 활성/삭제 무관 lookup.
 * @param parentDeleted      S5-2-3-1 — 부모가 삭제 상태인지 여부. true 면 부모 복구 먼저 필요 안내.
 * @param ttlExtendable      HF4-1 — 이 자원 종류가 보존기간 연장을 지원하는지 여부
 *                           ({@code MarkableTrashOperator.supportsTrashTtlExtension()} — 서버 가드와 동일 판정 SSOT).
 *                           false 면 연장 버튼 disabled + tooltip. ghost 행은 항상 false.
 * @param extendStepDays     HF4-1 — 연장 1회의 가산 일수 (= 운영 설정 TTL 일수). 버튼 라벨 "+N일 연장" 동적화용.
 * @param restoreBlock       MK4-5-1 — 복원을 막는 사유 ({@code TrashRestoreEvaluator} 판정 — 서버 가드와 동일 SSOT).
 *                           {@code null} 이면 막지 않는다. 값이 있으면 [복원] disabled + 그 값의 안내 문구를 tooltip 으로.
 *                           라벨과 문구를 값이 들고 있으므로 템플릿은 사유별 분기도 문구도 갖지 않는다.
 * @param driftId            MK4-5-1 — 이 자원의 열린 '휴지통 자원 소실' 문제 번호 (없으면 null).
 *                           <b>차단 판정에는 쓰지 않는다</b> — 막는 근거는 파일시스템이고, 이 값은 "어디를 눌러 보면 되는가"
 *                           만 답한다. 그래서 null 이어도 차단은 유지되고 안내만 다음 점검을 가리킨다.
 * @param permissionBlock    등급이 모자라 이 행을 다룰 수 없는 사유. 서버 가드와 같은 판정이고, 없으면 null 이다. 이 행의 다른 사유보다 먼저 보인다.
 */
public record TrashItemResponse(
		ResourceType resourceType,
		Long resourceId,
		String displayName,
		String originalPath,
		String trashedPath,
		Instant trashedAt,
		Instant expiresAt,
		boolean ttlWarning,
		boolean ghost,
		String childPreview,
		String typedName,
		ResourceType parentResourceType,
		Long parentResourceId,
		String parentDisplayName,
		boolean parentDeleted,
		boolean ttlExtendable,
		int extendStepDays,
		RestoreBlockReason restoreBlock,
		Long driftId,
		String purgeBlockReason,
		String permissionBlock
) {

	private static final String EXTEND_UNSUPPORTED = "이 자원 종류는 보존 기간을 연장할 수 없습니다.";

	/** 등급이 모자라 이 행의 동작이 모두 막혔는가. 표 위의 띠가 같은 사유를 말하므로 터치 기기의 버튼 아래 글자는 끈다. */
	public boolean permissionBlocked() {
		return permissionBlock != null;
	}

	public boolean restoreDisabled() {
		return permissionBlocked() || restoreBlock != null;
	}

	/** 복구 버튼의 비활성 사유. 막히지 않았으면 null 이다. */
	public String restoreReason() {
		if (permissionBlocked()) {
			return permissionBlock;
		}
		return restoreBlock == null ? null : restoreBlock.getGuidance();
	}

	public boolean extendDisabled() {
		return permissionBlocked() || !ttlExtendable;
	}

	/** 보존 기간 연장 버튼의 비활성 사유. 막히지 않았으면 null 이다. */
	public String extendReason() {
		if (permissionBlocked()) {
			return permissionBlock;
		}
		return ttlExtendable ? null : EXTEND_UNSUPPORTED;
	}

	public boolean purgeDisabled() {
		return permissionBlocked() || purgeBlockReason != null;
	}

	/** 영구 삭제와 유령 기록 정리 버튼의 비활성 사유. 참조가 남은 메인보드와 BIOS 펌웨어가 여기에 든다. */
	public String purgeReason() {
		return permissionBlocked() ? permissionBlock : purgeBlockReason;
	}

	/**
	 * 행 왼쪽에 차단 배지를 띄울 것인가. 사유가 스스로 판단한다 — 부모 삭제는 부모 줄에 이미
	 * 같은 문구가 있어 두 번 나오지 않게 한다.
	 */
	public boolean showsBlockBadge() {
		return restoreBlock != null && restoreBlock.isRowBadge();
	}

	/**
	 * 막힌 이유를 다른 화면에서 풀어야 하고, 갈 곳까지 알아낸 상태인가. 셋 중 하나라도 어긋나면
	 * 링크를 붙이지 않는다 — 눌러도 갈 곳이 없는 링크가 안내보다 나쁘다.
	 */
	public boolean hasDriftLink() {
		return restoreBlock != null && restoreBlock.hasNextScreen() && driftId != null;
	}

	/**
	 * 다른 화면에서 풀어야 하는데 아직 그 화면에 이 문제가 없는 상태인가. 점검이 아직 이 상태를
	 * 보지 못한 것이므로 "다음 점검에서 확인됩니다" 로 안내한다.
	 *
	 * <p>차단 근거가 파일시스템이라 점검보다 먼저 알 수 있어 생기는 정상적인 시차다. 이 시차를
	 * 숨기면 사용자가 없는 링크를 찾게 되므로 그대로 말한다.</p>
	 */
	public boolean awaitingScan() {
		return restoreBlock != null && restoreBlock.hasNextScreen() && driftId == null;
	}
}
