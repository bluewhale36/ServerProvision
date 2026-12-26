package com.example.serverprovision.global.lifecycle;

/**
 * 진행 중인 프로비저닝이 쓰는 자원을 묻는 확장점. 자원 관리 쪽은 이 인터페이스만 알고, 할당과 진행을 아는 프로비저닝 쪽이 구현한다.
 */
public interface RunningResourceProbe {

	/** 지금의 답. 부를 때마다 할당 전체를 읽으므로 목록은 한 번만 묻고 그 답을 나눠 쓴다. */
	RunningResources current();
}
