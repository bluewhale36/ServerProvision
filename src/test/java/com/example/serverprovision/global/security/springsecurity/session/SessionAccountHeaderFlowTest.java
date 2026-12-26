package com.example.serverprovision.global.security.springsecurity.session;

import com.example.serverprovision.global.job.controller.BackgroundJobController;
import com.example.serverprovision.global.job.service.BackgroundJobService;
import com.example.serverprovision.global.security.springsecurity.audit.AuthenticationEventLogger;
import com.example.serverprovision.global.security.springsecurity.authorization.MustChangePasswordSuccessHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.ReasonedAccessDeniedHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.SignupAccessPolicy;
import com.example.serverprovision.global.security.springsecurity.authorization.SuperAdminOnlyPolicy;
import com.example.serverprovision.global.security.springsecurity.config.PasswordEncoderConfig;
import com.example.serverprovision.global.security.springsecurity.config.SecurityConfig;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.global.security.springsecurity.domain.UserDetails_Impl;
import com.example.serverprovision.global.security.springsecurity.entity.Users;
import com.example.serverprovision.global.security.springsecurity.service.UsersService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 배경 작업 폴링의 응답에 계정 표식 머리가 실제 보안 체인과 인터셉터 체인을 지나 닿는지 본다.
 * 화면 스크립트는 이 응답 하나로 다른 탭의 로그인을 알아챈다.
 */
@WebMvcTest(controllers = BackgroundJobController.class)
@Import({SecurityConfig.class, PasswordEncoderConfig.class, SignupAccessPolicy.class, SuperAdminOnlyPolicy.class,
		ReasonedAccessDeniedHandler.class, MustChangePasswordSuccessHandler.class, AuthenticationEventLogger.class})
class SessionAccountHeaderFlowTest {

	@Autowired WebApplicationContext context;
	@MockitoBean BackgroundJobService backgroundJobService;
	@MockitoBean UsersService usersService;
	@MockitoBean UserDetailsService userDetailsService;
	@MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private static UserDetails_Impl account(long id, String username, boolean mustChangePassword) {
		Users users = Users.builder().id(id).username(username).password("x").name(username)
				.isEnabled(true).isLocked(false).mustChangePassword(mustChangePassword).build();
		return new UserDetails_Impl(users, List.of(Role.USER));
	}

	@Test
	@DisplayName("로그인한 폴링 — 응답 머리에 그 계정의 표식이 실리고, 계정이 다르면 값이 다르다")
	void poll_carriesTheSessionAccount() throws Exception {
		mvc.perform(get("/jobs").accept(MediaType.APPLICATION_JSON).with(user(account(7L, "hong.gildong", false))))
				.andExpect(status().isOk())
				.andExpect(header().string(SessionAccountHeaderInterceptor.HEADER, "7"));
		mvc.perform(get("/jobs").accept(MediaType.APPLICATION_JSON).with(user(account(8L, "kim.cheolsu", false))))
				.andExpect(status().isOk())
				.andExpect(header().string(SessionAccountHeaderInterceptor.HEADER, "8"));
	}

	@Test
	@DisplayName("초기 비밀번호 강제 변경 중인 계정의 폴링에도 표식이 실린다(강제 변경 인터셉터는 폴링을 되돌리지 않는다)")
	void poll_mustChangePasswordAccount_stillCarriesMark() throws Exception {
		mvc.perform(get("/jobs").accept(MediaType.APPLICATION_JSON).with(user(account(9L, "new.user", true))))
				.andExpect(status().isOk())
				.andExpect(header().string(SessionAccountHeaderInterceptor.HEADER, "9"));
	}

	@Test
	@DisplayName("세션 없는 폴링 — 401 이고 표식 머리가 없다(화면은 로그인 화면으로 간다)")
	void poll_withoutSession_is401WithoutMark() throws Exception {
		mvc.perform(get("/jobs").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist(SessionAccountHeaderInterceptor.HEADER));
	}
}
