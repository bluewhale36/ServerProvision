package com.example.serverprovision.management.bios.enums;

import java.util.Optional;

/**
 * 세팅 정의서나 할당이 이 BIOS 펌웨어를 직접 지정해 쓰는 깊이. 뒤로 갈수록 깊다.
 * 승인을 취소할 때 그 쓰임에 생기는 일을 깊이마다 한 문장으로 갖는다. 답은 프로비저닝이 만들어 이 꼴로 넘긴다.
 * 지정한 펌웨어가 미검증이면 굽기 해석이 건너뛰지 않고 기다린다({@code FirmwareAxisReason.NOT_APPROVED}). 문장은 그 동작을 말한다.
 */
public enum BiosFirmwareDesignatedUse {

    NONE(null),
    DEFINED("이 펌웨어를 지정한 세팅 정의서가 있습니다. 그 정의서로 개시한 서버는 다시 승인될 때까지 펌웨어 업데이트 단계에서 기다리고, "
            + "대기 시한이 지나면 실패합니다. 정의서에 BIOS 설정 단계가 있으면 개시가 막힙니다. 펌웨어를 바꿔야 다시 저장할 수 있습니다."),
    ASSIGNED("이 펌웨어를 지정한 할당이 있는 서버가 있습니다. 그 서버를 개시하면 다시 승인될 때까지 펌웨어 업데이트 단계에서 기다리고, "
            + "대기 시한이 지나면 실패합니다. 그 할당의 정의서에 BIOS 설정 단계가 있으면 개시가 막힙니다."),
    RUNNING("이 펌웨어를 지정한 할당으로 프로비저닝 중인 서버가 있습니다. 펌웨어 업데이트 단계에 들어가지 않은 서버는 다시 승인될 때까지 "
            + "그 단계에서 기다리고, 대기 시한이 지나면 실패합니다. 이미 그 단계에 들어가 BIOS 를 굽기 전인 서버는 BIOS 굽기를 건너뜁니다. "
            + "BIOS 설정 단계가 있으면 대기하거나 실패합니다.");

    private final String revokeWarning;

    BiosFirmwareDesignatedUse(String revokeWarning) {
        this.revokeWarning = revokeWarning;
    }

    /** 승인을 취소할 때 알릴 문장. 쓰이지 않으면 비어 있다. */
    public Optional<String> revokeWarning() {
        return Optional.ofNullable(revokeWarning);
    }
}
