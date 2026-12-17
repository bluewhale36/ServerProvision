package com.example.serverprovision.convention.fixture.global.redfish;

/** 구조 규칙 고정 예제: BMC 에 요청을 보내는 서비스. 컨트롤러가 직접 쓰면 A8 위반이다. */
public class SamplePowerService {

	public SamplePowerResult reset() {
		return new SamplePowerResult("sent");
	}
}
