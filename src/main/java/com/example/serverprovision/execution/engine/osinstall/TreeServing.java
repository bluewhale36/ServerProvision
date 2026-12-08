package com.example.serverprovision.execution.engine.osinstall;

import com.example.serverprovision.execution.installtree.vo.InstallTree;

/**
 * 설치 트리를 쓰는 리눅스 설치(RHEL · Ubuntu)의 서빙 토큰 하나가 가리키는 공통 내용(E4-1-c-4). 원장은 착수 때 이 값으로 meta 를
 * 적고, 뒷정리는 매체의 ISO 로 트리 보유를 반납한다. 설치 설정(kickstart · autoinstall)은 계열의 서빙 record 가 따로 갖는다.
 */
public interface TreeServing {

    InstallTree tree();

    InstallMedia media();

    InstallDisk disk();
}
