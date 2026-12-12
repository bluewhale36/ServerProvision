package com.example.serverprovision.global.security.springsecurity.session;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.util.matcher.RequestMatcher;

import static org.assertj.core.api.Assertions.assertThat;

class ExpiredSessionScriptRequestFilterTest {

	private static final String NAVIGATION_MARK = "X-Navigation";

	private final SessionRegistry sessionRegistry = new SessionRegistryImpl();
	private final RequestMatcher answeredWithLoginScreen = request -> request.getHeader(NAVIGATION_MARK) != null;
	private final ExpiredSessionScriptRequestFilter filter =
			new ExpiredSessionScriptRequestFilter(sessionRegistry, answeredWithLoginScreen);

	@Test
	@DisplayName("만료 표시된 세션의 스크립트 요청은 401 로 끊고 뒤 필터로 넘기지 않는다. 세션은 그대로 둔다")
	void expiredSession_scriptRequest_isCutWith401() throws Exception {
		MockHttpSession session = registered();
		sessionRegistry.getSessionInformation(session.getId()).expireNow();
		MockHttpServletRequest request = requestWith(session);
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, response, chain);

		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(chain.getRequest()).isNull();
		assertThat(session.isInvalid()).isFalse();
	}

	@Test
	@DisplayName("만료 표시된 세션이어도 로그인 화면으로 답할 요청은 뒤 필터로 넘긴다")
	void expiredSession_navigation_passes() throws Exception {
		MockHttpSession session = registered();
		sessionRegistry.getSessionInformation(session.getId()).expireNow();
		MockHttpServletRequest request = requestWith(session);
		request.addHeader(NAVIGATION_MARK, "1");
		MockFilterChain chain = new MockFilterChain();

		filter.doFilter(request, new MockHttpServletResponse(), chain);

		assertThat(chain.getRequest()).isSameAs(request);
	}

	@Test
	@DisplayName("만료되지 않은 세션, 등록소에 없는 세션, 세션 없는 요청은 그대로 넘긴다. 세션을 새로 만들지 않는다")
	void liveOrNoSession_passes() throws Exception {
		MockHttpServletRequest live = requestWith(registered());
		MockFilterChain liveChain = new MockFilterChain();
		filter.doFilter(live, new MockHttpServletResponse(), liveChain);
		assertThat(liveChain.getRequest()).isSameAs(live);

		MockHttpServletRequest unregistered = requestWith(new MockHttpSession());
		MockFilterChain unregisteredChain = new MockFilterChain();
		filter.doFilter(unregistered, new MockHttpServletResponse(), unregisteredChain);
		assertThat(unregisteredChain.getRequest()).isSameAs(unregistered);

		MockHttpServletRequest anonymous = new MockHttpServletRequest("GET", "/jobs");
		MockFilterChain anonymousChain = new MockFilterChain();
		filter.doFilter(anonymous, new MockHttpServletResponse(), anonymousChain);
		assertThat(anonymousChain.getRequest()).isSameAs(anonymous);
		assertThat(anonymous.getSession(false)).isNull();
	}

	private MockHttpSession registered() {
		MockHttpSession session = new MockHttpSession();
		sessionRegistry.registerNewSession(session.getId(), "hong.gildong");
		return session;
	}

	private static MockHttpServletRequest requestWith(MockHttpSession session) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/jobs");
		request.setSession(session);
		return request;
	}
}
