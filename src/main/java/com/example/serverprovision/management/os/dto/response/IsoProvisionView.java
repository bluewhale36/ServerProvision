package com.example.serverprovision.management.os.dto.response;

/**
 * 설치 환경 · 패키지 그룹을 제공한 ISO 한 건의 뷰 모델.
 * 같은 OS 안에서도 여러 버전의 ISO 가 같은 환경을 제공하므로 버전과 ISO 이름을 함께 보인다.
 */
public record IsoProvisionView(
		Long isoId,
		String osVersion,
		String name
) {

}
