package com.example.serverprovision.provisioning.assignment.exception;

import com.example.serverprovision.global.exception.ConflictException;
import lombok.Getter;

import java.util.UUID;

/**
 * 정의서의 BIOS 설정을 이 서버에 적용할 수 없다. 템플릿이 구울 BIOS 펌웨어를 기준이나 호환으로 두지 않거나 값이 그 펌웨어와 맞지 않는 경우다.
 *
 * <p>정상 흐름에서는 발동하지 않는다. 서버 상세의 할당 창이 같은 판정({@code AssignmentBlockKind.BIOS_SETTING_BLOCKED})으로
 * 정의서를 잠근다. 여기까지 오는 것은 직접 보낸 요청과 낡은 화면의 제출뿐이다. advice 에 따로 등록하지 않는다.
 * 상위 타입 핸들러가 {@code @ResponseStatus(409)} 를 계층 탐색으로 읽는다.</p>
 */
@Getter
public class BiosSettingNotApplicableException extends ConflictException {

    private final UUID guestServerId;

    public BiosSettingNotApplicableException(UUID guestServerId, String reason) {
        super(reason);
        this.guestServerId = guestServerId;
    }
}
