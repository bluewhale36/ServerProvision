package com.example.serverprovision.provisioning.biossetting;

/**
 * 진행 중인 서버가 그 템플릿을 쓰는지를 묻는 확장점. 할당 쪽이 구현한다 — 할당한 뒤 정의서에서 뺀 템플릿은
 * 정의서의 참조({@link BiosSettingTemplateUsageChecker})로는 보이지 않는다.
 */
public interface BiosSettingTemplateRunningUseProbe {

    boolean isUsedByRunningServer(Long templateId);
}
