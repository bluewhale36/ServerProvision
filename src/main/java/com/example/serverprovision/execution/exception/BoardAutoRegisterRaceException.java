package com.example.serverprovision.execution.exception;

import com.example.serverprovision.execution.engine.boot.PxeRetryNotice;
import com.example.serverprovision.global.exception.ConflictException;
import com.example.serverprovision.management.board.enums.Vendor;

/**
 * 같은 새 모델을 다른 서버가 방금 자동 등록했다(S23-2-4 D3). 등록은 롤백되고 다음 부팅이 그 보드로 등록된다.
 * 정상 수렴 경로라 409 로 두어 ERROR 가 아닌 WARN 으로 남긴다.
 */
public class BoardAutoRegisterRaceException extends ConflictException implements PxeRetryNotice {

    private final String modelName;

    public BoardAutoRegisterRaceException(Vendor vendor, String modelName) {
        super("같은 모델의 다른 서버가 방금 메인보드를 등록했습니다. 다음 부팅에서 그 보드로 등록됩니다: "
                + vendor.getDisplayName() + " " + modelName);
        this.modelName = modelName;
    }

    @Override
    public String pxeNotice() {
        return "board model " + modelName + " was just registered by another server. retrying...";
    }
}
