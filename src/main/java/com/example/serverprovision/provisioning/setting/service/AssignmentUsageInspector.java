package com.example.serverprovision.provisioning.setting.service;

/**
 * 정의서를 쓰는 할당 수를 묻는 확장점. {@code assignment} 가 구현한다 — 정의서 쪽이 할당을 직접 부르면
 * 두 패키지가 서로를 참조하게 된다.
 *
 * <p>이 수는 삭제를 막지 않는다. 할당은 정의서의 사본이라 정의서를 지워도 남고, 화면이 그 사실을 알릴 때만 쓴다.</p>
 */
public interface AssignmentUsageInspector {

    /** 이 정의서로 만든 할당 가운데 앞으로 쓰일 수 있는 것의 수. 완료된 서버와 회수된 서버의 할당은 세지 않는다. */
    long countReferencing(Long definitionId);
}
