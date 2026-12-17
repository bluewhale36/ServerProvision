package com.example.serverprovision.provisioning.setting.enums;

/**
 * 정의서가 구울 BIOS 펌웨어와 BIOS 세팅 템플릿 하나의 관계(U12). 템플릿 조회 창의 줄마다 '굽을 펌웨어' 배지가 이 이름과 색을 쓴다.
 * 낱말과 색은 DESIGN.md 6절에 이미 있는 것을 쓴다(호환 = 청록, 불일치 = 주황. 디자인 세션 판정).
 * 고를 수 없는 것은 {@link #PINNED_UNDECLARED} 뿐이다. '최신 버전' 정의서는 선언하지 않아도 고를 수 있다(S25-3 D5, U10 A9).
 */
public enum BiosTemplateTargetRelation {

    /** 보드 하나에 지정한 버전을 기준이나 호환으로 둔다. */
    PINNED_DECLARED("호환", "n-badge-teal"),
    /** 보드 하나에 지정한 버전을 선언하지 않는다. 고를 수 없다. */
    PINNED_UNDECLARED("불일치", "n-badge-orange"),
    /** '최신 버전' 정의서이고 지금 굽기 목표를 선언한다. */
    LATEST_DECLARED("호환", "n-badge-teal"),
    /** '최신 버전' 정의서이고 지금 굽기 목표를 선언하지 않는다. 고를 수는 있고 할당 · 개시가 막는다. */
    LATEST_UNDECLARED("불일치", "n-badge-orange"),
    /** 그 메인보드에 구울 BIOS 펌웨어(승인 · 활성)가 없다. */
    NO_TARGET("-", null);

    private final String label;
    private final String cssClass;

    BiosTemplateTargetRelation(String label, String cssClass) {
        this.label = label;
        this.cssClass = cssClass;
    }

    public boolean selectable() {
        return this != PINNED_UNDECLARED;
    }

    /** 배지로 그리는가. 목표가 없으면 '-' 글자만 둔다. */
    public boolean badged() {
        return cssClass != null;
    }

    public String label() {
        return label;
    }

    public String cssClass() {
        return cssClass;
    }
}
