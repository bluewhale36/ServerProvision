package com.example.serverprovision.global.security.springsecurity.config;

import java.util.Set;
import com.example.serverprovision.global.exception.DocumentNavigationAcceptFilter;
import com.example.serverprovision.global.security.springsecurity.authorization.MustChangePasswordSuccessHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.ReasonedAccessDeniedHandler;
import com.example.serverprovision.global.security.springsecurity.authorization.SuperAdminOnlyPolicy;
import com.example.serverprovision.global.security.springsecurity.authorization.SignupAccessPolicy;
import com.example.serverprovision.global.security.springsecurity.session.ExpiredSessionScriptRequestFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.context.annotation.Import;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.session.ConcurrentSessionFilter;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
@EnableWebSecurity
@Import(SessionRegistryConfig.class)   // MA8 — 이 체인을 가져오는 슬라이스 테스트도 세션 등록소를 함께 받게
@RequiredArgsConstructor
@Slf4j
public class SecurityConfig {

	private final SignupAccessPolicy signupAccessPolicy;
	private final MustChangePasswordSuccessHandler successHandler;
	private final SessionRegistry sessionRegistry;   // MA8 D-8 — 다른 사용자의 세션 만료용(UserSessionExpirer)
	private final SuperAdminOnlyPolicy superAdminOnlyPolicy;              // HF29 — 의미는 hasRole("SUPER_ADMIN") 그대로 + 거절 사유
	private final ReasonedAccessDeniedHandler reasonedAccessDeniedHandler;   // HF29 — 거절 사유를 403 화면 · JSON 에 싣는다

	@Bean
	@Order(2)   // S19-1 — 게스트 채널 체인(@Order(1)) 뒤의 웹 화면 체인
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
				.csrf(AbstractHttpConfigurer::disable)
				// HF43: 웹 화면은 세션으로만 인증한다. Basic 을 받으면 브라우저가 기억한 자격 증명이 요청마다 세션의 사용자를 덮고,
				// 로그아웃해도 그 사용자로 남는다. 게스트 채널의 Basic 은 GuestSecurityConfig 의 체인이 따로 받는다.

				.authorizeHttpRequests( req -> req
						// S18 D-8 — 비인증 화면(로그인 · 최초 관리자 등록)이 디자인 시스템 자산을 받아야 한다. 페이지 스크립트 디렉토리
						// (/management/** 등)는 컨트롤러 경로와 겹치므로 열지 않는다 — 인증 뒤에만 쓰인다.
						.requestMatchers("/global/**", "/css/**", "/fonts/**", "/icons/**", "/vendor/**", "/favicon.ico").permitAll()
						// ERROR: 비인증 404 · 500 이 로그인으로 튀지 않게. ASYNC: SSE 처럼 첫 요청에서 이미 인가된 스트림의 비동기 디스패치가
						// 로그아웃 뒤 다시 인가에 걸려 "response already committed" ERROR 를 남기지 않게(CP5 F-4) — ASYNC 는 원 요청이 통과한 뒤에만 온다.
						.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
						.requestMatchers("/resources/**").permitAll()
						// /api/pxe/v1/** 는 S19-1 부터 GuestSecurityConfig(@Order(1)) 의 게스트 체인이 받는다 — 이 체인에는 오지 않는다.
						.requestMatchers("/login").permitAll()
						.requestMatchers("/signup").access(signupAccessPolicy)   // MA8 — 부트스트랩(관리자 부재) 중에만 열린다
						.requestMatchers("/users", "/users/**").access(superAdminOnlyPolicy)   // MA8 — 사용자 관리는 최고 관리자 전용 · HF29 사유
						.anyRequest().authenticated()
				)

				// 세션 없는 요청에 답하는 방식이다. 위에서부터 먼저 맞는 것을 쓴다.
				// XHR 폼 제출(form-submit.js)과 브라우저의 문서 이동은 로그인 화면으로 보낸다. XHR 의 302 는 XhrRedirectFilter 가
				// 200 + X-Redirect-Location 으로 바꾸고 form-submit.js 가 브라우저 이동으로 받는다(HF9 경로).
				// 그 밖의 요청(화면 스크립트의 fetch, 비브라우저)은 401 로 답한다. Basic 을 요구하지 않는다(HF43).
				// 요구하면 브라우저가 자체 로그인 창을 띄우고, 거기 넣은 자격 증명을 끌 때까지 기억한다.
				// HTML 조각을 받는 fetch 에도 로그인 화면을 주지 않는다. 주면 스크립트가 그것을 화면 안에 끼워 넣고,
				// 거기서 누른 로그인이 바깥 폼을 제출해 비밀번호가 주소에 실린다.
				.exceptionHandling(ex -> ex
						.defaultAuthenticationEntryPointFor(toLogin(), answeredWithLoginScreen())
						.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
								AnyRequestMatcher.INSTANCE)
						.accessDeniedHandler(reasonedAccessDeniedHandler))

				.requestCache(cache -> cache.requestCache(navigationRequestCache()))

				.formLogin( form -> form
						.loginPage("/login")
						.loginProcessingUrl("/login")
						.successHandler(successHandler)   // S18 D-14 — 초기 비밀번호 계정은 변경 화면으로
						.failureUrl("/login?error=true")
						.usernameParameter("username")
						.passwordParameter("password")
				)

				// MA8 D-8 — 동시 세션 수는 제한하지 않고(-1) 등록만 한다. 만료 표시된 세션의 다음 요청은 로그인 화면으로 돌아간다.
				.sessionManagement(session -> session
						.maximumSessions(-1)
						.sessionRegistry(sessionRegistry)
						.expiredUrl("/login?expired"))

				// 만료 표시된 세션의 스크립트 요청은 ConcurrentSessionFilter 앞에서 401 로 끊고 세션을 남긴다. 그 필터가 받으면
				// 세션을 지우며 /login?expired 로 보내는데, 화면의 주기 요청이 그 응답을 받으면 안내가 보이지 않고 사라진다.
				// 조각을 받는 요청이 로그인 화면을 받아 화면 안에 끼워 넣는 일도 함께 막는다.
				.addFilterBefore(new ExpiredSessionScriptRequestFilter(sessionRegistry, answeredWithLoginScreen()),
						ConcurrentSessionFilter.class)

				.logout( logout -> logout
						.logoutUrl("/logout")
						.invalidateHttpSession(true)
						.deleteCookies("JSESSIONID")
				);

		return http.build();
	}

	private static LoginUrlAuthenticationEntryPoint toLogin() {
		return new LoginUrlAuthenticationEntryPoint("/login");
	}

	/**
	 * 로그인 화면으로 답할 요청. XHR 폼 제출, 브라우저의 문서 이동, 문서 이동 표시가 없는 클라이언트의 HTML 요청이다.
	 * 세션 없는 요청과 만료된 세션의 요청이 같은 기준을 쓴다. 여기에 들지 않는 스크립트 요청은 401 로 답한다.
	 */
	private static RequestMatcher answeredWithLoginScreen() {
		return new OrRequestMatcher(
				xhrFormSubmit(), DocumentNavigationAcceptFilter::isDocumentNavigation, htmlWithoutFetchMetadata());
	}

	/**
	 * 폼 가로채기가 보내는 제출. 리다이렉트를 받아 브라우저 이동으로 바꾸는 코드가 그쪽에만 있다.
	 * 같은 표식을 다는 조각 GET 은 그 코드가 없어 넣지 않는다. 넣으면 응답을 버리면서 세션 종료 안내까지 잃는다.
	 */
	private static RequestMatcher xhrFormSubmit() {
		return new AndRequestMatcher(
				new RequestHeaderRequestMatcher("X-Requested-With", "XMLHttpRequest"),
				request -> !HttpMethod.GET.matches(request.getMethod()));
	}

	/**
	 * 로그인 뒤 돌아갈 자리로 브라우저가 문서 이동으로 표시한 GET 만 기억한다. 기본 규칙은 스크립트의 요청과 POST 도
	 * 기억해서, 세션 없이 그 요청이 지나간 뒤 로그인하면 JSON 이나 HTML 조각이 화면에 떴다.
	 * 조각을 받는 요청은 Accept 가 화면 이동과 같아 Accept 로는 가르지 못한다.
	 */
	private static HttpSessionRequestCache navigationRequestCache() {
		HttpSessionRequestCache cache = new HttpSessionRequestCache();
		cache.setRequestMatcher(new AndRequestMatcher(
				request -> HttpMethod.GET.matches(request.getMethod()),
				DocumentNavigationAcceptFilter::isDocumentNavigation));
		return cache;
	}

	/**
	 * 문서 이동인지 표시하지 않는 클라이언트(옛 브라우저, curl)가 HTML 을 받겠다고 밝힌 요청. 이때만 Accept 로 판정한다.
	 * 모든 형식을 받는다는 표시만으로는 화면 이동으로 보지 않는다(fetch 와 curl 의 기본값이다).
	 */
	private static RequestMatcher htmlWithoutFetchMetadata() {
		MediaTypeRequestMatcher acceptsHtml = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
		acceptsHtml.setIgnoredMediaTypes(Set.of(MediaType.ALL));
		return new AndRequestMatcher(
				new NegatedRequestMatcher(new RequestHeaderRequestMatcher("Sec-Fetch-Dest")), acceptsHtml);
	}

	@Bean
	public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
		return authenticationConfiguration.getAuthenticationManager();
	}
}
