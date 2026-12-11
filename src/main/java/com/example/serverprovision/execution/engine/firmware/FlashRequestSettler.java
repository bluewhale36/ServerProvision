package com.example.serverprovision.execution.engine.firmware;

import java.time.LocalDateTime;

/**
 * 굽기 요청의 결과를 그 굽기 시작 기록에 적는 자리. 프로비저닝의 굽기와 BIOS 자료 수집의 굽기가 각자 구현한다.
 * 응답을 받지 못한 요청은 여기로 오지 않는다. 그 기록은 작업 경로 없이 열린 채 남는다.
 *
 * @param <E> 굽기 시작 기록을 남겼다는 사건
 */
public interface FlashRequestSettler<E> {

    /** 요청이 받아들여졌다. 받은 작업 경로를 적는다. */
    void accepted(E recorded, String taskPath);

    /** 요청이 받아들여지지 않았다. 굽기는 시작되지 않았으므로 기록을 닫는다. */
    void rejected(E recorded, LocalDateTime now);
}
