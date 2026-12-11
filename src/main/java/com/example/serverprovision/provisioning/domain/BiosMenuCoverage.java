package com.example.serverprovision.provisioning.domain;

/**
 * 속성 JSON 의 설정이 편집 화면의 어디에 서는지를 센 것.
 *
 * @param placed              탭에서 닿는 화면에 메뉴 XML 의 컨트롤로 놓인 설정
 * @param appended            메뉴 경로가 가리키는 화면에 덧붙인 설정
 * @param unplaced            놓이지도 덧붙지도 못한 설정
 * @param missingFromRegistry 메뉴 XML 에는 놓였지만 속성 JSON 에 없는 설정
 */
public record BiosMenuCoverage(int placed, int appended, int unplaced, int missingFromRegistry) {
}
