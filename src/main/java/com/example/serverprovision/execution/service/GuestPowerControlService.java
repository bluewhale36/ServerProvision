package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.dto.response.GuestServerDetailResponse;
import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.exception.DisruptiveActionRejectedException;
import com.example.serverprovision.global.redfish.PowerControlResult;
import com.example.serverprovision.global.redfish.RedfishPowerService;
import com.example.serverprovision.global.redfish.RedfishResetType;
import com.example.serverprovision.global.redfish.RedfishTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.function.Function;

/**
 * 운영자의 전원 조작과 전원 상태 조회가 지나는 한 곳. BMC 에 요청을 보내기 전에 그 BMC 가 이 서버의 것인지
 * 보드 시리얼로 대조한다. BMC 주소는 진단이 한 번 모은 값이라, 주소가 바뀐 뒤에는 저장된 주소에서 다른 서버의
 * BMC 가 답할 수 있다. 대조에 걸리면 명령도 조회도 보내지 않고 사유를 실패 결과로 돌려준다.
 *
 * <p>트랜잭션을 열지 않는다. BMC 왕복이 DB 연결을 붙잡지 않게 한다.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GuestPowerControlService {

    private final GuestServerQueryService guestServerQueryService;
    private final FirmwareUpdateProvider firmwareUpdateProvider;
    private final RedfishPowerService redfishPowerService;

    /** 현재 전원 상태. 다른 서버의 전원 상태를 이 서버의 것으로 보이지 않도록 조회도 신원을 대조한다. */
    public PowerControlResult state(UUID serverId) {
        return afterIdentityConfirmed(serverId, guestServerQueryService.findDetail(serverId).redfishTarget(),
                redfishPowerService::powerState);
    }

    /** 전원 명령 하나를 보낸다. 화면이 버튼을 막는 상태에서 직접 요청하면 같은 사유로 거절한다. */
    public PowerControlResult reset(UUID serverId, RedfishResetType type) {
        GuestServerDetailResponse server = guestServerQueryService.findDetail(serverId);
        if (server.powerBlockReason() != null) {
            throw new DisruptiveActionRejectedException(serverId, server.powerBlockReason());
        }
        return afterIdentityConfirmed(serverId, server.redfishTarget(),
                target -> redfishPowerService.reset(target, type));
    }

    /** 꺼져 있으면 켜고 켜져 있으면 다시 시작한다. 운영자의 재시도 뒤 전원 넣기가 부른다. */
    public PowerControlResult powerOnOrRestart(UUID serverId) {
        return afterIdentityConfirmed(serverId, guestServerQueryService.findDetail(serverId).redfishTarget(),
                redfishPowerService::powerOnOrRestart);
    }

    /** 신원이 맞을 때만 BMC 에 요청을 보낸다. 보낼지는 사유 문장이 아니라 신원 결과로 판정한다. */
    private PowerControlResult afterIdentityConfirmed(UUID serverId, RedfishTarget target,
                                                      Function<RedfishTarget, PowerControlResult> request) {
        if (!target.bmcDetected()) {
            return PowerControlResult.unsupported();
        }
        IdentityCheck check = firmwareUpdateProvider.checkIdentity(target, target.boardSerial());
        if (check.identity() == BmcIdentity.MATCHED) {
            return request.apply(target);
        }
        log.warn("[power] {} — BMC 신원 대조를 통과하지 못해 BMC 에 요청을 보내지 않았다 : {} · {}",
                serverId, check.identity(), check.failure());
        return PowerControlResult.failed(null, check.refusalReason());
    }
}
