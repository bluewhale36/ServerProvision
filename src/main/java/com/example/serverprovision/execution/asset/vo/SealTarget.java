package com.example.serverprovision.execution.asset.vo;

import com.example.serverprovision.global.marker.MarkerLayout;

/**
 * 봉인할 자산 하나.
 *
 * @param location     자산 본체와 표지의 자리
 * @param layout       표지 배치(디렉터리 안 또는 파일 옆)
 * @param resourceType 표지의 {@code resourceType}(구획별)
 * @param ordinal      표지의 {@code resourceId} 로 적을 슬롯 서수
 * @param filename     표지의 {@code attributes.filename}. 봉인 실패를 알릴 때도 이 이름을 쓴다
 */
public record SealTarget(SealedFileLocation location, MarkerLayout layout, String resourceType, long ordinal, String filename) {
}
