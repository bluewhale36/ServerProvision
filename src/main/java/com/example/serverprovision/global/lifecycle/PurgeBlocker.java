package com.example.serverprovision.global.lifecycle;

import com.example.serverprovision.global.marker.ResourceType;

/**
 * 자원의 영구 삭제를 막는 참조. 그 자원을 따라 휴지통에 가지 않는 다른 도메인의 기록이 구현한다.
 * 자원 도메인은 이 인터페이스만 알고, 구현은 그 기록을 가진 도메인에 둔다. 메인보드를 참조하는 서버 하드웨어 기록과
 * BIOS 세팅 템플릿, BIOS 펌웨어를 참조하는 BIOS 세팅 템플릿이 여기에 든다.
 */
public interface PurgeBlocker {

	/** 어느 자원 종류의 영구 삭제를 막는가. */
	ResourceType guards();

	/** 그 자원을 참조하는 기록이 남아 있으면 "등록된 서버 2 대" 같은 명사구, 없으면 {@code null}. */
	String remainingReference(Long resourceId);
}
