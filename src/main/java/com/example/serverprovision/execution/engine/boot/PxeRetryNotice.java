package com.example.serverprovision.execution.engine.boot;

/**
 * /boot 를 처리하다 이 예외로 재시도 스크립트를 낼 때 게스트 콘솔에 띄울 사유다(S23-2-4).
 * 구현하지 않은 예외는 공통 문구를 쓴다. iPXE 콘솔은 영문만 그리므로 ASCII 로 쓴다.
 */
public interface PxeRetryNotice {

    String pxeNotice();
}
