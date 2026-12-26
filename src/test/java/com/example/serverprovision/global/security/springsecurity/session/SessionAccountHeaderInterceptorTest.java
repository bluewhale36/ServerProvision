package com.example.serverprovision.global.security.springsecurity.session;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.security.springsecurity.domain.UserDetails_Impl;
import com.example.serverprovision.global.security.springsecurity.entity.Users;
import com.example.serverprovision.global.security.springsecurity.guest.GuestAuthenticationToken;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 응답 머리의 계정 표식은 웹 계정으로 로그인한 요청에만 실린다. 같은 계정이면 로그인을 다시 해도 값이 같다. */
class SessionAccountHeaderInterceptorTest {

	private final SessionAccountHeaderInterceptor interceptor = new SessionAccountHeaderInterceptor();

	private static UserDetails_Impl principal(long id, String username) {
		Users user = Users.builder().id(id).username(username).password("x").name(username).isEnabled(true).isLocked(false).build();
		return new UserDetails_Impl(user, List.of(Role.USER));
	}

	private static void loginAs(UserDetails_Impl principal) {
		SecurityContextHolder.getContext().setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
	}

	private String headerOf() {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertThat(interceptor.preHandle(new MockHttpServletRequest("GET", "/jobs"), response, new Object())).isTrue();
		return response.getHeader(SessionAccountHeaderInterceptor.HEADER);
	}

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("웹 계정으로 로그인한 요청 — 그 계정의 표식이 머리에 실리고 요청은 그대로 지나간다")
	void webAccount_headerCarriesMark() {
		UserDetails_Impl principal = principal(7L, "hong.gildong");
		loginAs(principal);

		assertThat(headerOf()).isEqualTo(principal.accountMark()).isEqualTo("7");
	}

	@Test
	@DisplayName("같은 계정의 새 로그인은 같은 표식, 다른 계정은 다른 표식이다")
	void mark_sameAccountSameValue() {
		loginAs(principal(7L, "hong.gildong"));
		String first = headerOf();
		loginAs(principal(7L, "hong.gildong"));   // 로그인마다 principal 객체는 새로 만들어진다
		String again = headerOf();
		loginAs(principal(8L, "kim.cheolsu"));
		String other = headerOf();

		assertThat(again).isEqualTo(first);
		assertThat(other).isNotEqualTo(first);
	}

	@Test
	@DisplayName("인증이 없거나 익명이면 머리를 싣지 않는다")
	void anonymous_noHeader() {
		assertThat(headerOf()).isNull();

		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
				"key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
		assertThat(headerOf()).isNull();
	}

	@Test
	@DisplayName("게스트 채널의 principal 에는 머리를 싣지 않는다")
	void guestPrincipal_noHeader() {
		SecurityContextHolder.getContext().setAuthentication(
				GuestAuthenticationToken.authenticated(new GuestPrincipal(UUID.randomUUID(), UUID.randomUUID())));

		assertThat(headerOf()).isNull();
	}
}
