package com.example.serverprovision.management.bios.enums;

/**
 * 승인하려는 BIOS 펌웨어와 BIOS 세팅 템플릿 하나의 관계. 승인 창의 줄 하나가 되고, 줄의 상태 배지가 이 이름과 색을 쓴다.
 * 선언 순서가 창에 보이는 순서다. 호환으로 더할 수 있는 것은 {@link #ADDABLE} 뿐이다.
 */
public enum BiosApprovalTemplateRelation {

    /** 선언이 없고 값이 모두 맞는다. 호환으로 더할 수 있다. */
    ADDABLE("추가 가능", "n-badge-green"),
    /** 선언이 없고 맞지 않는 값이 있다. */
    MISMATCHED("불일치", "n-badge-orange"),
    /** 선언이 없고, 이 펌웨어의 자료를 읽을 수 없어 대 보지 못했다. */
    UNJUDGED("대조 불가", "n-badge-orange"),
    /** 이미 호환 펌웨어로 들어 있다. */
    COMPATIBLE("호환", "n-badge-teal"),
    /** 이 펌웨어가 템플릿의 기준이다. */
    BASE("기준", "n-badge-gray");

    private final String label;
    private final String cssClass;

    BiosApprovalTemplateRelation(String label, String cssClass) {
        this.label = label;
        this.cssClass = cssClass;
    }

    public boolean addable() {
        return this == ADDABLE;
    }

    /** 이 펌웨어가 이미 템플릿의 기준이거나 호환인가. */
    public boolean declared() {
        return this == COMPATIBLE || this == BASE;
    }

    public String label() {
        return label;
    }

    public String cssClass() {
        return cssClass;
    }
}
