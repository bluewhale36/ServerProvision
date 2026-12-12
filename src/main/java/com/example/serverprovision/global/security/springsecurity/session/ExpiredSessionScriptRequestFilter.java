package com.example.serverprovision.global.security.springsecurity.session;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 만료 표시된 세션으로 온 스크립트 요청을 401 로 끊고 세션은 남겨 둔다.
 *
 * <p>{@code ConcurrentSessionFilter} 는 만료된 세션의 첫 요청에서 세션을 지우고 {@code /login?expired} 로 보낸다.
 * 그 첫 요청이 화면의 주기 요청이면 스크립트가 응답을 보이지 않아 세션 종료 안내가 사라진다.
 * 세션을 남겨 두면 다음 화면 이동이 그 안내를 받는다.</p>
 *
 * <p>빈으로 등록하지 않는다. 등록하면 서블릿 필터로도 한 번 더 걸린다.</p>
 */
@RequiredArgsConstructor
public class ExpiredSessionScriptRequestFilter extends OncePerRequestFilter {

	private final SessionRegistry sessionRegistry;
	private final RequestMatcher answeredWithLoginScreen;

	@Override
	protected void doFilterInternal(
			HttpServletRequest request, HttpServletResponse response, FilterChain filterChain
	) throws ServletException, IOException {
		if (hasExpiredSession(request) && !answeredWithLoginScreen.matches(request)) {
			response.setStatus(HttpStatus.UNAUTHORIZED.value());
			return;
		}
		filterChain.doFilter(request, response);
	}

	private boolean hasExpiredSession(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session == null) {
			return false;
		}
		SessionInformation information = sessionRegistry.getSessionInformation(session.getId());
		return information != null && information.isExpired();
	}
}
