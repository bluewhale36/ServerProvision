package com.example.serverprovision.global.security.springsecurity.session;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 계정 표식 머리를 배경 작업 폴링에만 건다. 모든 화면이 5 초마다 부르는 요청이고, 화면 스크립트가 읽는 응답이 이것뿐이다. */
@Configuration
@RequiredArgsConstructor
public class SessionAccountWebConfig implements WebMvcConfigurer {

	/** 화면 스크립트(account-watch.js, background-jobs.js)가 부르는 주소와 같아야 한다. */
	static final String POLLED_PATH = "/jobs";

	private final SessionAccountHeaderInterceptor interceptor;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(interceptor).addPathPatterns(POLLED_PATH);
	}
}
