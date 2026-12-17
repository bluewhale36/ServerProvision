package com.example.serverprovision.execution.collection.engine;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.service.BmcIdentityProbe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 수집의 한 주기가 BMC 에 명령을 보내기 전에 하는 신원 대조. 그 주기의 대상과 서버의 보드 시리얼로 본다.
 * 결과에 따라 무엇을 할지는 단계마다 다르므로 단계가 정한다.
 */
@Component
@RequiredArgsConstructor
public class CollectionIdentity {

    private static final String LOG_TAG = "collection";

    private final BmcIdentityProbe identityProbe;

    public BmcIdentity of(CollectionContext context) {
        return identityProbe.probe(context.provider(), context.target(),
                context.detail().getBoardSerial(), context.detail(), LOG_TAG);
    }
}
