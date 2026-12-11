package com.example.serverprovision.execution.exception;

import com.example.serverprovision.execution.engine.boot.PxeRetryNotice;
import com.example.serverprovision.global.exception.NotFoundException;
import com.example.serverprovision.management.board.enums.Vendor;

/**
 * 처음 보는 모델로 부팅했는데 같은 이름의 보드가 휴지통에 있어 자동 등록하지 않는다(S23-2-4 D2).
 * 사람이 지운 보드를 시스템이 되살리지 않고, 휴지통 행도 이름을 차지하는 유일성 제약을 지킨다.
 */
public class BoardModelInTrashException extends NotFoundException implements PxeRetryNotice {

    private final String modelName;

    public BoardModelInTrashException(Vendor vendor, String modelName) {
        super("휴지통의 같은 메인보드 모델을 복구해야 합니다: " + vendor.getDisplayName() + " " + modelName);
        this.modelName = modelName;
    }

    @Override
    public String pxeNotice() {
        return "board model " + modelName + " is in trash. restore it on the console. retrying...";
    }
}
