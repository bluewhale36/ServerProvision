package com.example.serverprovision.global.security.springsecurity.session;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 계정 표식 머리의 실제 등록 설정. 화면 스크립트가 5 초마다 부르는 배경 작업 폴링에만 걸린다. */
class SessionAccountWebConfigTest {

	/** 등록된 인터셉터를 꺼내 보기 위한 얇은 하위 클래스. getInterceptors 는 protected 다. */
	private static final class ExposedRegistry extends InterceptorRegistry {
		List<Object> registered() {
			return getInterceptors();
		}
	}

	private static boolean intercepted(MappedInterceptor mapped, String path) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
		ServletRequestPathUtils.parseAndCache(request);   // PathPattern 매칭은 미리 파싱한 경로를 읽는다
		return mapped.matches(request);
	}

	@Test
	@DisplayName("배경 작업 폴링(/jobs)만 대상이다. 일반 화면, 단건 조회, 정적 자산에는 걸리지 않는다")
	void onlyThePolledPathIsIntercepted() {
		ExposedRegistry registry = new ExposedRegistry();
		new SessionAccountWebConfig(new SessionAccountHeaderInterceptor()).addInterceptors(registry);
		MappedInterceptor mapped = (MappedInterceptor) registry.registered().getFirst();

		assertThat(intercepted(mapped, "/jobs")).isTrue();
		assertThat(intercepted(mapped, "/jobs/abc")).isFalse();
		assertThat(intercepted(mapped, "/provisioning/server")).isFalse();
		assertThat(intercepted(mapped, "/global/style.css")).isFalse();
	}
}
