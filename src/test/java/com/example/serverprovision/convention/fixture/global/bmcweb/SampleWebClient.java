package com.example.serverprovision.convention.fixture.global.bmcweb;

/** 구조 규칙 고정 예제: BMC 웹 화면에 요청을 보내는 클라이언트. 컨트롤러가 직접 쓰면 A8 위반이다. */
public class SampleWebClient {

	public String get() {
		return "ok";
	}
}
