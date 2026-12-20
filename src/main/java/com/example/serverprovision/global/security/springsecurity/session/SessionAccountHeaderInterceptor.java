package com.example.serverprovision.global.security.springsecurity.session;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 응답 머리에 지금 세션의 계정 표식을 싣는다. 화면은 그려질 때 받은 표식과 견줘, 다른 탭의 로그인으로 계정이 바뀐 것을 안다.
 * 웹 계정이 아닌 principal(익명, 게스트 채널)에는 싣지 않는다. 거는 경로는 {@link SessionAccountWebConfig} 가 정한다.
 */
@Component
public class SessionAccountHeaderInterceptor implements HandlerInterceptor {

	public static final String HEADER = "X-Session-Account";

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		CurrentActor.webPrincipal().ifPresent(principal -> response.setHeader(HEADER, principal.accountMark()));
		return true;
	}
}
