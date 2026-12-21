package com.example.serverprovision.global.security.springsecurity.controller;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.security.springsecurity.domain.UserDetails_Impl;
import com.example.serverprovision.global.security.springsecurity.entity.Users;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 레이아웃이 읽는 현재 사용자. 화면에 심는 계정 표식은 principal 이 내는 표식과 같아야 응답 머리와 견줄 수 있다. */
class CurrentUserModelAdviceTest {

	private final CurrentUserModelAdvice advice = new CurrentUserModelAdvice();

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("로그인한 요청 — 이름, 아이디, 계정 표식이 principal 의 것과 같다")
	void loggedIn_carriesAccountMark() {
		Users user = Users.builder().id(42L).username("hong.gildong").password("x").name("홍길동").isEnabled(true).isLocked(false).build();
		UserDetails_Impl principal = new UserDetails_Impl(user, List.of(Role.USER));
		SecurityContextHolder.getContext().setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

		CurrentUserModelAdvice.CurrentUser current = advice.currentUser();

		assertThat(current.username()).isEqualTo("hong.gildong");
		assertThat(current.name()).isEqualTo("홍길동");
		assertThat(current.accountMark()).isEqualTo(principal.accountMark()).isEqualTo("42");
		assertThat(current.superAdmin()).isFalse();
	}

	@Test
	@DisplayName("인증이 없으면 현재 사용자가 없다")
	void anonymous_isNull() {
		assertThat(advice.currentUser()).isNull();
	}
}
