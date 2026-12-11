package com.example.serverprovision.execution.collection.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * BIOS 자료 수집이 실패한 까닭. 실패마다 그 뒤에 서버를 어떻게 둘지를 스스로 가진다.
 * 굽기 전의 실패는 BIOS 가 바뀌지 않았으므로 잠금을 푼다. 굽는 도중의 실패는 BIOS 의 상태를 알 수 없어 잠근다.
 * 구운 뒤의 실패는 BIOS 가 정상으로 구워졌으므로 다시 기다릴 수 있다.
 */
@Getter
@RequiredArgsConstructor
public enum BiosCollectionFailure {

    FIRMWARE_UNUSABLE(Aftermath.RELEASED, null, "펌웨어 파일을 사용할 수 없어 수집을 시작하지 못했습니다."),
    POWER_OFF_FAILED(Aftermath.RELEASED, null, "서버 전원을 끄지 못해 수집을 그만두었습니다."),
    BMC_UNREACHABLE(Aftermath.RELEASED, null, "BMC 에 연결하지 못해 수집을 그만두었습니다."),
    BMC_IDENTITY_MISMATCH(Aftermath.RELEASED, null, "BMC 가 이 서버의 것이 아니어서 수집을 그만두었습니다."),
    FLASH_REJECTED(Aftermath.RELEASED, null, "BMC 가 굽기 요청을 받아들이지 않았습니다."),
    FLASH_NOT_STARTED(Aftermath.RELEASED, null, "굽기 요청의 응답을 받지 못했고 BMC 가 굽기를 시작하지 않았습니다."),
    FLASH_FAILED(Aftermath.LOCKED, null, "BIOS 굽기가 실패했습니다."),
    FLASH_TIMEOUT(Aftermath.LOCKED, null, "BIOS 굽기가 시한 안에 끝나지 않았습니다."),
    FLASH_UNSETTLED(Aftermath.LOCKED, null, "굽기 요청이 BMC 에 전달됐는지 확인하지 못했습니다. "
            + "BMC 가 아직 굽는 중일 수 있으므로 BMC 에서 굽기가 끝났는지 먼저 확인해야 합니다."),
    VERSION_MISMATCH(Aftermath.LOCKED, null, "구운 뒤 읽은 버전이 고른 펌웨어의 버전과 다릅니다."),
    RETURN_TIMEOUT(Aftermath.RETRYABLE, BiosCollectionStage.FLASHED, "전원을 넣은 뒤 서버가 돌아오지 않았습니다."),
    VERSION_UNREADABLE(Aftermath.RETRYABLE, BiosCollectionStage.FLASHED, "BMC 에서 BIOS 버전을 읽지 못했습니다."),
    BMC_UNREACHABLE_AFTER_FLASH(Aftermath.RETRYABLE, BiosCollectionStage.FLASHED, "구운 뒤 BMC 에 연결하지 못했습니다."),
    MATERIAL_FETCH_FAILED(Aftermath.RETRYABLE, BiosCollectionStage.VERIFIED, "BMC 에서 BIOS 자료를 받지 못했습니다."),
    MATERIAL_NOT_STORED(Aftermath.RETRYABLE, BiosCollectionStage.VERIFIED, "BMC 에서 받은 BIOS 자료를 저장하지 못했습니다.");

    private final Aftermath aftermath;
    /** 재시도하면 다시 여는 단계. 재시도할 수 없는 실패는 null 이다. 자료를 받지 못한 실패는 굽기와 전원을 건드리지 않고 자료 받기만 다시 한다. */
    private final BiosCollectionStage retryStage;
    private final String message;

    /** 실패한 뒤 그 서버를 어떻게 두는가. */
    public enum Aftermath {
        /** 잠금을 푼다. 다시 수집하거나 할당, 개시할 수 있다. */
        RELEASED,
        /** 할당, 개시, 새 수집을 막는다. 출구는 회수다. */
        LOCKED,
        /** 잠그지 않는다. 재시도하면 그 실패의 단계부터 다시 한다. */
        RETRYABLE
    }
}
