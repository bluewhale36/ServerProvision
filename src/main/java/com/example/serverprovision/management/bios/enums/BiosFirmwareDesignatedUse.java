package com.example.serverprovision.management.bios.enums;

import java.util.Optional;

/**
 * 세팅 정의서나 할당이 이 BIOS 펌웨어를 직접 지정해 쓰는 깊이. 뒤로 갈수록 깊다.
 * 승인을 취소할 때 그 쓰임에 생기는 일을 깊이마다 한 문장으로 갖는다. 답은 프로비저닝이 만들어 이 꼴로 넘긴다.
 */
public enum BiosFirmwareDesignatedUse {

    NONE(null),
    DEFINED("이 펌웨어를 지정한 세팅 정의서가 있습니다. 그 정의서는 BIOS 를 굽지 않고, 'BIOS 설정' 단계가 있으면 개시가 막힙니다. "
            + "펌웨어를 바꿔야 다시 저장할 수 있습니다."),
    ASSIGNED("이 펌웨어를 지정한 할당이 있는 서버가 있습니다. 그 서버는 BIOS 를 굽지 않고, 'BIOS 설정' 단계가 있으면 개시가 막힙니다."),
    RUNNING("이 펌웨어를 지정한 할당으로 프로비저닝 중인 서버가 있습니다. 아직 BIOS 를 굽지 않은 서버는 BIOS 굽기를 건너뛰고, "
            + "'BIOS 설정' 단계가 있으면 대기하거나 실패합니다.");

    private final String revokeWarning;

    BiosFirmwareDesignatedUse(String revokeWarning) {
        this.revokeWarning = revokeWarning;
    }

    /** 승인을 취소할 때 알릴 문장. 쓰이지 않으면 비어 있다. */
    public Optional<String> revokeWarning() {
        return Optional.ofNullable(revokeWarning);
    }
}
