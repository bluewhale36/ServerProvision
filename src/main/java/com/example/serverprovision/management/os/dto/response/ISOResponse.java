package com.example.serverprovision.management.os.dto.response;

import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.management.os.entity.ISO;

import java.util.List;

/**
 * ISO 목록/상세 응답 필드.
 *
 * <p>MK2 — {@code isDeprecated} 스칼라 + {@code state} (LifecycleStage 어휘) 추가.
 * 클라이언트가 boolean 조합을 직접 하지 않도록 서버에서 환산해 내려준다.</p>
 */
public record ISOResponse(
		Long id,
		String name,
		String isoPath,
		String description,
		boolean isEnabled,
		boolean isDeleted,
		boolean isDeprecated,
		LifecycleStage state,
		boolean extracted,
		// S23-1 — [추출] 버튼을 보일지. 런처의 서버 가드와 같은 OSName.extractable() 판정이다.
		boolean extractable,
		List<String> providedEnvironmentCodes,
		int providedPackageGroupCount,
		IntegrityStatus integrityStatus,
		boolean inProgress,
		boolean extractionInProgress,
		// R2-2 — 부모(OSMetadata) lifecycle 이 자식 ISO 의 해당 액션을 막는가. 뷰의 버튼 disable + tooltip 근거.
		// 서버 가드와 동일한 LifecycleEntity.blocksChildXxx() 결과를 그대로 캡처 (UI ↔ 서버 드리프트 0).
		boolean parentBlocksEnable,
		boolean parentBlocksRestore,
		boolean parentBlocksUndeprecate,
		// E4-1-b-2 D-20 — 등록 뒤 버전 확인 실패 사유(null = 정상). 목록의 '등록 실패' 배지와 사유 줄의 재료.
		String registrationFailure
) {

	public static ISOResponse from(ISO entity) {
		List<String> envCodes = entity.getProvidedEnvironments().stream()
				.map(e -> e.getEnvironmentCode().getValue())
				.sorted()
				.toList();
		// 부모 OSMetadata 는 영속 ISO 에선 항상 non-null(FK) 이나, 방어적으로 null 이면 차단 0 으로 둔다.
		var parent = entity.getOsMetadata();
		boolean pBlocksEnable = parent != null && parent.blocksChildEnable();
		boolean pBlocksRestore = parent != null && parent.blocksChildRestore();
		boolean pBlocksUndeprecate = parent != null && parent.blocksChildUndeprecate();
		return new ISOResponse(
				entity.getId(),
				entity.getName(),
				entity.getIsoPath(),
				entity.getDescription(),
				entity.isEnabled(),
				entity.isDeleted(),
				entity.isDeprecated(),
				entity.currentStage(),
				entity.isExtractionComplete(),
				parent != null && parent.getOsName().extractable(),
				envCodes,
				entity.getProvidedPackageGroups().size(),
				entity.getLastIntegrityStatus() != null ? entity.getLastIntegrityStatus() : IntegrityStatus.NOT_VERIFIED,
				false,
				false,
				pBlocksEnable,
				pBlocksRestore,
				pBlocksUndeprecate,
				entity.getRegistrationFailure()
		);
	}

	/**
	 * S5-12 — 진행 중 ISO_REGISTRATION background job 의 placeholder. DB 영속 전이라 id 는 null,
	 * state 는 영속 후 의도된 ACTIVE 로 두고 시각 분리는 {@link #inProgress} 가 책임진다.
	 * 액션 버튼 / 무결성 검증 등은 list.html 에서 {@code iso.inProgress} 분기로 모두 비활성화.
	 * 배경 작업 정보에는 이름이 없어 name 은 null 이고, 화면은 이 행의 제목으로 경로를 보인다.
	 */
	public static ISOResponse inProgress(String isoPath) {
		return new ISOResponse(
				null,
				null,
				isoPath,
				null,
				false,
				false,
				false,
				LifecycleStage.ACTIVE,
				false,
				false,
				List.of(),
				0,
				IntegrityStatus.NOT_VERIFIED,
				true,
				false,
				false,
				false,
				false,
				null
		);
	}

	/**
	 * S5-12 hotfix — COMPS_EXTRACTION job 이 동일 isoPath 에 대해 active 인 경우 {@code extractionInProgress=true}.
	 * 사용자 수동 추출 버튼 disabled 의 근거. base ISOResponse 를 그대로 두고 플래그만 갱신.
	 */
	public ISOResponse withExtractionInProgress(boolean value) {
		return new ISOResponse(
				id, name, isoPath, description, isEnabled, isDeleted, isDeprecated,
				state, extracted, extractable, providedEnvironmentCodes, providedPackageGroupCount,
				integrityStatus, inProgress, value,
				parentBlocksEnable, parentBlocksRestore, parentBlocksUndeprecate, registrationFailure
		);
	}
}
