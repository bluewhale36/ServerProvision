package com.example.serverprovision.convention.fixture.global.bmcweb;

/** 구조 규칙 고정 예제: BMC 웹 화면의 요청을 모은 인터페이스. 컨트롤러가 직접 쓰면 A8 위반이다. */
public interface SampleWebApi {

	String read();
}
