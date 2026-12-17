package com.example.serverprovision.global.ui.enums;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.service.TypedNameVerifier;
import com.example.serverprovision.global.ui.exception.ModalContextNotFoundException;
import org.springframework.ui.Model;

/**
 * 지연 로드하는 확인 창(modal fragment)의 종류(S5-6). 컨트롤러는 분기 없이 상수의 {@link #resolveModel} 과
 * {@link #fragmentView} 만 부른다.
 *
 * <p>대부분의 확인 창은 자원을 찾지 않고 표시 문장을 JS 가 폼의 data 속성으로 채우므로 기본 구현을 쓴다.
 * 자원을 찾거나(PURGE · DRIFT_ACCEPT_HASH) 모델이 필요 없는(TRASH_RESULT) 상수만 재정의한다.</p>
 */
public enum ConfirmModalType {

	/**
	 * 영구 삭제 확인 창(S5-6-1). 자원의 displayName 을 기대값으로 담아 응답하고,
	 * 사용자가 입력한 자원명이 일치할 때만 폼 재제출이 열린다.
	 */
	PURGE("fragments/management/confirm-purge :: modalCard") {
		@Override
		public void resolveModel(
				ResourceType resourceType, Long resourceId,
				TypedNameVerifier verifier, Model model
		) {
			model.addAttribute("expectedName", verifier.resolveExpectedName(resourceType, resourceId));
			super.resolveModel(resourceType, resourceId, verifier, model);
		}
	},

	/** 휴지통으로 보내는 삭제의 확인 창(S5-6-2). 표시 정보(label, extra)는 JS 가 form 의 data 속성으로 채운다. */
	SOFT_DELETE("fragments/management/confirm-soft-delete :: modalCard"),

	/** 사용 중단 권고 확인 창(S5-6-2). */
	DEPRECATE("fragments/management/confirm-deprecate :: modalCard"),

	/** 사용 중단 권고를 거두는 확인 창(R1-3). DEPRECATE 의 역동작이다. */
	UNDEPRECATE("fragments/management/confirm-undeprecate :: modalCard"),

	/** 활성화 확인 창. 대상 이름은 JS 가 폼의 data 속성으로 채운다. */
	ENABLE("fragments/management/confirm-toggle :: enableCard"),

	/** 비활성화 확인 창. 활성화 창과 제목, 확인 버튼만 다르다. */
	DISABLE("fragments/management/confirm-toggle :: disableCard"),

	/** 메인보드 지원 승인 확인 창. */
	SUPPORT_APPROVE("fragments/management/confirm-toggle :: supportApproveCard"),

	/** 메인보드를 미검증으로 되돌리는 확인 창. 영향받는 서버 수는 보이지 않고 고정 문장 하나다(사용자 결정). */
	SUPPORT_REVOKE("fragments/management/confirm-toggle :: supportRevokeCard"),

	/**
	 * 휴지통에서 복구하는 확인 창(S5-6-2). 하위 자원 함께 복구 안내는 JS 가
	 * form 의 data-cascade-true-title / data-cascade-true-desc 에서 채운다.
	 */
	RESTORE("fragments/management/confirm-restore :: modalCard"),

	/**
	 * 휴지통 보존 기간 연장 확인 창(HF4-1). 표시 정보(자원 라벨, 가산 일수)는 JS 가 form 의 data 속성으로 채운다.
	 * 종전에는 연장 form 이 deprecate modal 을 차용해 제목/버튼이 "Deprecated 표시" 로 뜨던 것의 해소 (F-2).
	 */
	EXTEND_TTL("fragments/management/confirm-extend :: modalCard"),

	/**
	 * 드리프트 적용 확인 창(R9-3). 문구(라벨, 권장 조치)는 JS 가 form 의 data 속성에서 채운다.
	 * 종전에는 restore modal 을 차용해 "복구할까요?" 가 떠 GHOST_DB_ROW(행 영구 삭제)와 반대 의미를 안내했다.
	 */
	DRIFT_APPLY("fragments/maintenance/reconciliation-modals :: applyModalCard"),

	/**
	 * 드리프트 보관 확인 창(R9-3). 종전 soft-delete modal 차용(제목 "자원 삭제")이 "자원이 지워진다" 로
	 * 읽히던 것의 해소.
	 * <p>MK4-1 — '보고 닫기'(다음 점검에 다시 뜨는 착시)를 '보관'(보관 기간 · 사유를 남기고
	 * 그동안만 내림)으로 바꾸면서 개명했다.</p>
	 */
	DRIFT_SNOOZE("fragments/maintenance/reconciliation-modals :: snoozeModalCard"),

	/**
	 * 내용 변경 감지의 [해결] — 현재 내용을 정본으로 수용. 영구 삭제와 같은 등급의 승인 의식이라
	 * 자원명 입력을 받는다({@code TypedNameGuard} 가 서버에서 같은 값을 검증).
	 *
	 * <p>종전에는 이 입력칸이 상세 화면에 늘 펼쳐져 있었다. 다른 종류는 [해결] 을 눌러야 확인 창이
	 * 뜨는데 이 종류만 입력칸이 먼저 보여, 같은 무게의 액션이 서로 다른 모양이었다.</p>
	 */
	DRIFT_ACCEPT_HASH("fragments/maintenance/reconciliation-modals :: acceptHashModalCard") {
		@Override
		public void resolveModel(
				ResourceType resourceType, Long resourceId,
				TypedNameVerifier verifier, Model model
		) {
			// 기대 자원명은 영구 삭제와 같은 경로로 얻는다 — 활성 자원도 조회 대상이다.
			model.addAttribute("expectedName", verifier.resolveExpectedName(resourceType, resourceId));
			super.resolveModel(resourceType, resourceId, verifier, model);
		}
	},

	/**
	 * 휴지통 동작 결과 안내 창(S5-6-3). JS 가 title / message / hint 를 모두 채운다.
	 * resourceType / resourceId 는 endpoint signature 일관성을 위해 받지만 사용하지 않는다.
	 */
	TRASH_RESULT("fragments/management/trash-result-modal :: modalCard") {
		@Override
		public void resolveModel(
				ResourceType resourceType, Long resourceId,
				TypedNameVerifier verifier, Model model
		) {
			// 모델 없음. fragment markup 만 응답.
		}
	};

	private final String fragmentView;

	ConfirmModalType(String fragmentView) {
		this.fragmentView = fragmentView;
	}

	/**
	 * modal 별 model 준비. 기본은 자원을 찾지 않고 resourceType · resourceId 만 담는다(조각의 디버그 표기용).
	 * 자원 lookup 실패는 {@link ModalContextNotFoundException} 으로 통일한다.
	 */
	public void resolveModel(
			ResourceType resourceType, Long resourceId,
			TypedNameVerifier verifier, Model model
	) {
		model.addAttribute("resourceType", resourceType.name());
		model.addAttribute("resourceId", resourceId);
	}

	/** Thymeleaf fragment view 이름 ({@code "templateName :: fragmentName"}). Controller 가 그대로 return 한다. */
	public String fragmentView() {
		return fragmentView;
	}
}
