package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.enums.RetryBlock;
import lombok.RequiredArgsConstructor;

import java.util.Optional;

/**
 * 펌웨어 업데이트 단계의 실패가 재시도에 대해 어떤 종류인가. 종류가 재시도를 막는 사유를 스스로 가진다.
 * 선언 순서가 엄한 정도다. 같은 시각의 실패 행이 여럿이면 뒤의 종류를 따른다.
 */
@RequiredArgsConstructor
public enum FirmwareFailureKind {

    /** 굽기 전이나 다 구운 뒤에 멈췄다. 재시도하면 엔진이 처리하지 않은 펌웨어만 굽는다. */
    RESUMABLE(null),

    /** 그 펌웨어를 굽지 못했다. 엔진이 그 펌웨어를 처리한 것으로 읽어 재시도해도 굽지 않는다. */
    NOT_FLASHED(RetryBlock.FIRMWARE_NOT_FLASHED),

    /** 굽는 중이었거나 구운 결과가 목표와 다르다. 원인을 모른 채 다시 구우면 장비가 부팅하지 못할 수 있다. */
    FLASH_UNCERTAIN(RetryBlock.FIRMWARE_FLASH);

    private final RetryBlock retryBlock;

    /** 이 종류의 실패가 재시도를 막는 사유. 이어 갈 수 있으면 비어 있다. */
    public Optional<RetryBlock> retryBlock() {
        return Optional.ofNullable(retryBlock);
    }
}
