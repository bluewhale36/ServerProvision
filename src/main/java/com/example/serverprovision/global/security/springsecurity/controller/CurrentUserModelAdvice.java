package com.example.serverprovision.global.security.springsecurity.controller;

import com.example.serverprovision.global.security.springsecurity.session.CurrentActor;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** 레이아웃의 계정 영역(S18 D-16)이 읽는 현재 사용자 — 비인증(로그인 화면 · 게스트 채널)은 null. */
@ControllerAdvice
public class CurrentUserModelAdvice {

	/** 레이아웃이 읽는 모델 이름. */
	public static final String ATTRIBUTE = "currentUser";

	/**
	 * @param mustChangePassword 초기 비밀번호 강제 변경 중인가(HF28) — 사이드바가 메뉴를 잠그는 근거. 강제 변경 인터셉터 · 변경 화면과
	 *                           같은 값(세션 principal 의 {@code mustChangePassword()})이라 화면과 서버 가드가 어긋나지 않는다
	 * @param accountMark        화면을 그린 계정의 표식. 응답 머리의 표식과 견줘 다른 탭의 로그인을 알아챈다
	 */
	public record CurrentUser(String username, String name, boolean superAdmin, boolean mustChangePassword, String accountMark) {
	}

	@ModelAttribute(ATTRIBUTE)
	public CurrentUser currentUser() {
		return resolve();
	}

	/** 지금 요청의 사용자. 예외 처리기가 그리는 화면에는 {@code @ModelAttribute} 가 불리지 않아 그 처리기가 직접 부른다. */
	public static CurrentUser resolve() {
		return CurrentActor.webPrincipal()
				.map(principal -> new CurrentUser(principal.getUsername(), principal.displayName(), principal.isSuperAdmin(),
						principal.mustChangePassword(), principal.accountMark()))
				.orElse(null);
	}
}
