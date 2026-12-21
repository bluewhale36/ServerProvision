package com.example.serverprovision.global.security.springsecurity.controller;

import com.example.serverprovision.global.security.springsecurity.authorization.ReasonedAccessDeniedHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.SuperAdminOnlyPolicy;
import com.example.serverprovision.global.exception.ErrorReason;
import com.example.serverprovision.global.security.springsecurity.audit.AuthLogCapture;
import com.example.serverprovision.global.security.springsecurity.audit.AuthenticationEventLogger;
import com.example.serverprovision.global.security.springsecurity.authorization.MustChangePasswordSuccessHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.SignupAccessPolicy;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S18 — 인증 경계의 최소 회귀: 실제 SecurityFilterChain(SecurityConfig)을 MockMvc 에 얹어 익명 · USER · ADMIN 이 어디까지 가는지와
 * 초기 비밀번호 계정의 로그인 목적지를 본다. 인증 판정 자체(UserDetailsService · 인코더)는 실물 인코더 + mock 사용자다.
 */
@WebMvcTest(controllers = LoginController.class)
@Import({SecurityConfig.class, PasswordEncoderConfig.class, SignupAccessPolicy.class,
		SuperAdminOnlyPolicy.class, ReasonedAccessDeniedHandler.class,   // HF29 — 웹 체인의 거절 사유
		 MustChangePasswordSuccessHandler.class,
		AuthenticationEventLogger.class})   // S20 — 인증 이벤트가 실제 체인에서 로그로 닿는지
class LoginPageSecurityTest {

	@Autowired WebApplicationContext context;
	@Autowired PasswordEncoder passwordEncoder;
	@Autowired SessionRegistry sessionRegistry;
	@MockitoBean UsersService usersService;
	@MockitoBean UserDetailsService userDetailsService;
	@MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private UserDetails_Impl user(String password, boolean mustChange, Role... roles) {
		Users u = Users.builder().id(1L).username("hong.gildong").password(passwordEncoder.encode(password)).name("홍길동")
				.isEnabled(true).isLocked(false).mustChangePassword(mustChange).build();
		return new UserDetails_Impl(u, List.of(roles));
	}

	@Test
	@DisplayName("익명 — /login 200(자산 링크 · 부트스트랩이면 등록 링크) · 보호 화면은 302 /login · 정적 자산은 통과")
	void anonymous_boundary() throws Exception {
		given(usersService.bootstrapOpen()).willReturn(true);
		mvc.perform(get("/login").accept(MediaType.TEXT_HTML))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("/global/auth.css")))
				.andExpect(content().string(containsString("href=\"/signup\"")));
		given(usersService.bootstrapOpen()).willReturn(false);
		mvc.perform(get("/login").accept(MediaType.TEXT_HTML))
				.andExpect(content().string(org.hamcrest.Matchers.not(containsString("href=\"/signup\""))));

		mvc.perform(get("/management/os").accept(MediaType.TEXT_HTML))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login"));
		mvc.perform(get("/global/style.css")).andExpect(status().isOk());
	}

	@Test
	@DisplayName("S27 계정 표식 meta — 로그인한 화면에는 그 계정의 표식이 심기고, 익명 화면(로그인 화면)에는 없다")
	void sessionAccountMeta_onlyForLoggedInScreens() throws Exception {
		UserDetails_Impl loggedIn = user("pw-1234!", false, Role.USER);
		given(usersService.bootstrapOpen()).willReturn(false);
		mvc.perform(get("/login").accept(MediaType.TEXT_HTML)
						.with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(loggedIn)))
				.andExpect(content().string(containsString(
						"<meta name=\"session-account\" content=\"" + loggedIn.accountMark() + "\"")));

		mvc.perform(get("/login").accept(MediaType.TEXT_HTML))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.not(containsString("session-account\" content"))));
	}

	@Test
	@DisplayName("세션 없는 XHR(X-Requested-With) 은 302 /login 이다. XhrRedirectFilter 가 브라우저 이동으로 바꾼다(CP5 C3)")
	void anonymous_xhr_redirectsToLogin() throws Exception {
		mvc.perform(post("/system/windows-install/oem-sync")
						.header("X-Requested-With", "XMLHttpRequest")
						.accept("application/json,text/html;q=0.9,*/*;q=0.5"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	@DisplayName("HF43 세션 없는 fetch 와 비브라우저 요청은 401 이고 Basic 을 요구하지 않는다")
	void anonymous_nonHtml_is401WithoutBasicChallenge() throws Exception {
		for (String accept : List.of("*/*", "application/json", "text/event-stream")) {
			mvc.perform(get("/management/os").header("Accept", accept))
					.andExpect(status().isUnauthorized())
					.andExpect(header().doesNotExist("WWW-Authenticate"));
		}
		mvc.perform(get("/management/os"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist("WWW-Authenticate"));
		mvc.perform(get("/management/os").header("Accept", "image/avif,image/webp,*/*;q=0.8"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("HF43 브라우저가 화면 이동에 보내는 Accept 그대로면 로그인 화면으로 간다")
	void anonymous_browserNavigationAccept_redirectsToLogin() throws Exception {
		mvc.perform(get("/management/os").header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	@DisplayName("HF43 스크립트의 요청은 로그인 뒤 돌아갈 자리로 기억하지 않는다. JSON 도 HTML 조각도 같다. 로그인하면 첫 화면으로 간다")
	void scriptRequest_isNotRememberedForAfterLogin() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.USER));
		MockHttpSession session = new MockHttpSession();

		var result = mvc.perform(get("/provisioning/server/1/power").session(session).accept(MediaType.ALL))
				.andExpect(status().isUnauthorized()).andReturn();
		assertThat(mvc.perform(get("/provisioning/server/1/power").accept(MediaType.ALL)).andReturn()
				.getRequest().getSession(false)).isNull();
		assertThat(result.getRequest().getSession().getAttributeNames().hasMoreElements()).isFalse();
		mvc.perform(post("/management/os").session(session).accept(MediaType.TEXT_HTML))   // 화면에서 낸 POST 도 기억하지 않는다
				.andExpect(redirectedUrl("/login"));
		mvc.perform(get("/provisioning/server/lookup/boards").session(session)   // HTML 조각을 받는 스크립트의 요청
						.accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "empty"))
				.andExpect(status().isUnauthorized());

		mvc.perform(post("/login").session(session).param("username", "hong.gildong").param("password", "NewPass99!"))
				.andExpect(redirectedUrl("/"));
	}

	@Test
	@DisplayName("HF43 HTML 조각을 받는 스크립트의 요청은 로그인 화면을 받지 않는다. 문서 이동만 로그인 화면으로 간다")
	void fragmentFetch_doesNotReceiveLoginPage() throws Exception {
		mvc.perform(get("/provisioning/server/lookup/boards").accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "empty"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist("WWW-Authenticate"))
				.andExpect(header().doesNotExist("Location"));
		mvc.perform(get("/provisioning/server").accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "document"))
				.andExpect(redirectedUrl("/login"));
		mvc.perform(post("/provisioning/server/1/edit").accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "document"))
				.andExpect(redirectedUrl("/login"));
		mvc.perform(get("/provisioning/server").accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "iframe"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("만료 표시된 세션의 스크립트 요청은 401 이고 세션을 지우지 않는다. 다음 화면 이동이 세션 종료 안내를 받는다")
	void expiredSession_scriptRequestLeavesNoticeForNavigation() throws Exception {
		MockHttpSession session = loggedInThenExpired();

		mvc.perform(get("/jobs").session(session).accept(MediaType.APPLICATION_JSON))   // 화면의 주기 요청
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist("Location"));
		mvc.perform(get("/provisioning/server/lookup/boards").session(session)   // HTML 조각을 받는 요청
						.accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "empty"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist("Location"));
		mvc.perform(get("/management/bios/1/bios/2/purge-modal").session(session)   // XHR 표식을 단 조각 GET(확인 창)
						.accept(MediaType.TEXT_HTML).header("X-Requested-With", "XMLHttpRequest").header("Sec-Fetch-Dest", "empty"))
				.andExpect(status().isUnauthorized());
		mvc.perform(post("/jobs/1/dismiss").session(session).accept(MediaType.APPLICATION_JSON))   // 상태를 바꾸는 스크립트 요청
				.andExpect(status().isUnauthorized());
		mvc.perform(get("/provisioning/server/stream").session(session).accept(MediaType.TEXT_EVENT_STREAM))
				.andExpect(status().isUnauthorized());
		assertThat(session.isInvalid()).isFalse();

		mvc.perform(get("/management/os").session(session).accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "document"))
				.andExpect(redirectedUrl("/login?expired"));
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	@DisplayName("만료 표시된 세션의 XHR 폼 제출과 문서 이동 표시가 없는 HTML 요청은 /login?expired 로 간다")
	void expiredSession_formSubmitAndPlainHtml_redirectToExpiredLogin() throws Exception {
		mvc.perform(post("/system/windows-install/oem-sync").session(loggedInThenExpired())
						.header("X-Requested-With", "XMLHttpRequest")
						.accept("application/json,text/html;q=0.9,*/*;q=0.5"))
				.andExpect(redirectedUrl("/login?expired"));
		mvc.perform(get("/management/os").session(loggedInThenExpired())
						.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"))
				.andExpect(redirectedUrl("/login?expired"));
	}

	@Test
	@DisplayName("세션 없는 조각 GET 은 XHR 표식을 달아도 401 이다. 리다이렉트를 받아 줄 코드가 폼 제출에만 있다")
	void anonymous_xhrFragmentGet_is401() throws Exception {
		mvc.perform(get("/management/bios/1/bios/2/purge-modal")
						.accept(MediaType.TEXT_HTML).header("X-Requested-With", "XMLHttpRequest").header("Sec-Fetch-Dest", "empty"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().doesNotExist("Location"));
	}

	private MockHttpSession loggedInThenExpired() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.USER));
		MockHttpSession session = new MockHttpSession();
		mvc.perform(post("/login").session(session).param("username", "hong.gildong").param("password", "NewPass99!"))
				.andExpect(redirectedUrl("/"));
		sessionRegistry.getSessionInformation(session.getId()).expireNow();
		return session;
	}

	@Test
	@DisplayName("HF43 브라우저의 문서 이동은 기억한다. 로그인하면 가려던 화면으로 간다")
	void navigation_isRememberedForAfterLogin() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.USER));
		MockHttpSession session = new MockHttpSession();

		mvc.perform(get("/management/os").session(session).accept(MediaType.TEXT_HTML).header("Sec-Fetch-Dest", "document"))
				.andExpect(redirectedUrl("/login"));

		mvc.perform(post("/login").session(session).param("username", "hong.gildong").param("password", "NewPass99!"))
				.andExpect(redirectedUrlPattern("**/management/os?continue"));
	}

	@Test
	@DisplayName("HF43 Basic 헤더로는 웹 화면에 인증되지 않는다. 맞는 비밀번호여도 세션 없는 요청으로 답한다")
	void basicHeader_doesNotAuthenticate() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.ADMIN));

		mvc.perform(get("/management/os").with(httpBasic("hong.gildong", "NewPass99!")).accept(MediaType.ALL))
				.andExpect(status().isUnauthorized())
				.andExpect(unauthenticated());
		mvc.perform(get("/management/os").with(httpBasic("hong.gildong", "NewPass99!")).accept(MediaType.TEXT_HTML))
				.andExpect(redirectedUrl("/login"));

		verify(userDetailsService, never()).loadUserByUsername(anyString());
	}

	@Test
	@DisplayName("HF43 로그인한 세션에 다른 사람의 Basic 헤더가 실려 와도 세션의 사용자로 처리한다")
	void basicHeader_doesNotReplaceSessionUser() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.ADMIN));

		mvc.perform(get("/management/os").accept(MediaType.TEXT_HTML)
						.with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("kim.user"))
						.with(httpBasic("hong.gildong", "NewPass99!")))
				.andExpect(authenticated().withUsername("kim.user"));

		verify(userDetailsService, never()).loadUserByUsername(anyString());
	}

	@Test
	@DisplayName("/signup 인가 — 부트스트랩 열림: 익명 통과 / 닫힘: 익명 302 (인증 사용자는 아래 두 테스트 — 등급과 무관하게 403)")
	void signup_authorization() throws Exception {
		given(usersService.bootstrapOpen()).willReturn(true);
		mvc.perform(get("/signup").accept(MediaType.TEXT_HTML)).andExpect(status().isNotFound());   // 통과 → 이 슬라이스에 UsersController 가 없어 404

		given(usersService.bootstrapOpen()).willReturn(false);
		mvc.perform(get("/signup").accept(MediaType.TEXT_HTML))
				.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
	}

	@Test
	@WithMockUser(roles = "USER")
	@DisplayName("/signup 인가 — 닫힘 + ROLE_USER 는 403")
	void signup_userForbidden() throws Exception {
		given(usersService.bootstrapOpen()).willReturn(false);
		mvc.perform(get("/signup").accept(MediaType.TEXT_HTML))
				.andExpect(status().isForbidden())
				.andExpect(request().attribute(ErrorReason.REQUEST_ATTRIBUTE,   // HF29 — 닫힌 이유
						"최초 관리자 등록은 관리자 계정이 하나도 없을 때만 열립니다. 계정 추가는 최고 관리자가 사용자 관리에서 합니다."));
	}

	@Test
	@WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
	@DisplayName("/signup 인가(MA8) — 닫힘이면 최고 관리자도 403(계정 생성은 /users/new)")
	void signup_closedEvenForSuperAdmin() throws Exception {
		given(usersService.bootstrapOpen()).willReturn(false);
		mvc.perform(get("/signup").accept(MediaType.TEXT_HTML)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("로그인 목적지 — 초기 비밀번호 계정은 /password/change?first=1 · 일반 계정은 / · 틀린 비밀번호는 /login?error=true")
	void login_destinations() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("Init1234!", true, Role.USER));
		mvc.perform(post("/login").param("username", "hong.gildong").param("password", "Init1234!"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/password/change?first=1"));

		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.USER));
		mvc.perform(post("/login").param("username", "hong.gildong").param("password", "NewPass99!"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"));

		mvc.perform(post("/login").param("username", "hong.gildong").param("password", "wrong"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login?error=true"));
	}

	@Test
	@WithMockUser
	@DisplayName("로그아웃 — 브라우저(Accept text/html)의 POST /logout 은 /login?logout 으로")
	void logout_post() throws Exception {
		mvc.perform(post("/logout").accept(MediaType.TEXT_HTML))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login?logout"));
	}

	@Test
	@DisplayName("S20 인증 로그 — 틀린 비밀번호는 WARN [auth.login.failed] BAD_CREDENTIALS · 성공은 INFO [auth.login] · 로그아웃은 [auth.logout] · 비밀번호는 어느 줄에도 없다")
	void auditLog_webChain() throws Exception {
		given(userDetailsService.loadUserByUsername("hong.gildong")).willReturn(user("NewPass99!", false, Role.ADMIN));
		try (AuthLogCapture capture = new AuthLogCapture()) {
			mvc.perform(post("/login").param("username", "hong.gildong").param("password", "wrong")
							.with(r -> { r.setRemoteAddr("192.168.1.5"); return r; }))
					.andExpect(redirectedUrl("/login?error=true"));
			mvc.perform(post("/login").param("username", "hong.gildong").param("password", "NewPass99!"))
					.andExpect(redirectedUrl("/"));
			mvc.perform(post("/logout").accept(MediaType.TEXT_HTML).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("hong.gildong")))
					.andExpect(redirectedUrl("/login?logout"));

			assertThat(capture.lines())
					.anySatisfy(l -> assertThat(l).startsWith("[auth.login.failed] user=hong.gildong reason=BAD_CREDENTIALS channel=web ip=192.168.1.5"))
					.anySatisfy(l -> assertThat(l).startsWith("[auth.login] user=hong.gildong roles=[").contains("ROLE_ADMIN").contains("channel=web"))
					.anySatisfy(l -> assertThat(l).startsWith("[auth.logout] user=hong.gildong"))
					.allSatisfy(l -> assertThat(l).doesNotContain("wrong").doesNotContain("NewPass99!"));
		}
	}
}
