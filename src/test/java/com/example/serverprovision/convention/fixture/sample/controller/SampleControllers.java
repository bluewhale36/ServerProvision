package com.example.serverprovision.convention.fixture.sample.controller;

import com.example.serverprovision.convention.fixture.global.bmcweb.SampleWebApi;
import com.example.serverprovision.convention.fixture.global.bmcweb.SampleWebClient;
import com.example.serverprovision.convention.fixture.global.redfish.SamplePowerResult;
import com.example.serverprovision.convention.fixture.global.redfish.SamplePowerService;
import com.example.serverprovision.convention.fixture.sample.entity.SampleEntity;
import com.example.serverprovision.convention.fixture.sample.repository.SampleRepository;
import org.springframework.transaction.annotation.Transactional;

/** 구조 규칙 고정 예제: 클래스에 @Transactional 을 둔 컨트롤러(A1). */
@Transactional
class TransactionalController {
}

/** 구조 규칙 고정 예제: 메서드에 @Transactional 을 두고 저장소 · 엔티티를 직접 쓰는 컨트롤러(A1 · A2 · A3). */
class LeakyController {
	private SampleRepository repository;

	@Transactional
	void save(String name, int[] counts) {
		repository.save(new SampleEntity());
	}
}

/** 구조 규칙 고정 예제: BMC 에 요청을 보내는 서비스를 직접 쓰는 컨트롤러(A8). */
class BmcCallingController {
	private SamplePowerService powerService;

	SamplePowerResult reset() {
		return powerService.reset();
	}
}

/** 구조 규칙 고정 예제: BMC 웹 클라이언트를 직접 쓰는 컨트롤러(A8). */
class BmcWebClientController {
	String read(SampleWebClient client) {
		return client.get();
	}
}

/** 구조 규칙 고정 예제: BMC 웹 요청 인터페이스를 직접 쓰는 컨트롤러(A8). */
class BmcWebApiController {
	String read(SampleWebApi api) {
		return api.read();
	}
}

/** 구조 규칙 고정 예제: BMC 패키지의 값 타입만 쓰는 컨트롤러. A8 에 걸리지 않는다. */
class BmcResultController {
	SamplePowerResult show(SamplePowerResult result) {
		return result;
	}
}

/** 구조 규칙 고정 예제: 규칙을 모두 지키는 컨트롤러. */
class CleanController {
	String show() {
		return "view";
	}
}
