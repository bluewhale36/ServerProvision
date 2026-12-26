package com.example.serverprovision.provisioning.biossetting.vo;

/** BIOS 세팅 템플릿을 고른 세팅 정의서 하나. 휴지통의 정의서도 복구할 수 있어 템플릿의 삭제를 막는다. */
public record TemplateReference(String definitionName, boolean inTrash) {

    /** 화면에 보일 이름. 정의서 목록의 기본 화면에는 휴지통의 정의서가 없어 어디에 있는지를 함께 말한다. */
    public String label() {
        return inTrash ? definitionName + "(휴지통)" : definitionName;
    }
}
