package com.example.serverprovision.global.marker;

/**
 * 자원의 내용이 등록한 때와 다르다는 점검 결과가 아직 닫히지 않았는지 묻는 확장점. 점검 영역이 구현한다.
 * 지문을 다시 계산하지 않고 정밀 점검이 남긴 결과를 읽으므로, 자주 도는 판정(굽기 목표 해석)이 불러도 된다.
 */
public interface ContentChangeProbe {

	boolean isContentChanged(ResourceType resourceType, Long resourceId);
}
