package com.example.serverprovision.provisioning.setting.exception;

import com.example.serverprovision.global.exception.FieldBoundConflictException;

/**
 * 비활성 자원을 정의서가 가리킬 때의 거절(409). 그 자원을 고르는 폼의 칸에 오류로 붙는다.
 *
 * <p>폼은 메인보드를 고를 수 없게 막아 그리고, 그 밖의 비활성 자원은 후보에서 뺀다.
 * 그래서 이 예외는 직접 보낸 요청이나 편집 중에 자원 상태가 바뀐 경우에만 나온다.
 * 사용 중단 권고 자원은 거절하지 않는다. 화면이 확인 창과 배지로 알린다.</p>
 */
public class DisabledResourceReferenceException extends FieldBoundConflictException {

    public DisabledResourceReferenceException(String fieldName, String resourceDescription) {
        super("비활성화된 자원은 정의서에 사용할 수 없습니다: " + resourceDescription, fieldName);
    }
}
