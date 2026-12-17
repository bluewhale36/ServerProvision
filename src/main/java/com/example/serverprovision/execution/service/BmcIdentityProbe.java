package com.example.serverprovision.execution.service;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.IdentityFailure;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.global.redfish.RedfishTarget;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * BMC 신원 판정의 phase 무관 부분(E3-1 D-6 — E2-2 {@code BmcIdentityGuard} 에서 추출): 보드 시리얼 대조와,
 * 도달 불가일 때 같은 MAC 의 현재 주소를 다시 찾아 갱신하는 일까지. 원장 기록(즉시 실패 · 시한 실패)은
 * 컨텍스트를 아는 phase 별 가드가 각자 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BmcIdentityProbe {

    private final BmcAddressRediscovery addressRediscovery;

    /**
     * 판정 — MATCHED 면 그대로. UNREACHABLE 이면 주소를 다시 찾아 detail 을 갱신해 두고(다음 주기가 새 주소로
     * 다시 본다) UNREACHABLE 을 돌려준다. MISMATCHED 는 사건이라 손대지 않고 돌려준다.
     */
    public BmcIdentity probe(FirmwareUpdateProvider provider, RedfishTarget target,
                             String expectedBoardSerial, GuestServerDetail detail, String logTag) {
        BmcIdentity identity = provider.verifyIdentity(target, expectedBoardSerial);
        rediscoverWhenUnreachable(identity, detail, logTag);
        return identity;
    }

    /** {@link #probe} 와 같은 판정에 확인하지 못한 까닭을 더해 돌려준다. */
    public IdentityCheck inspect(FirmwareUpdateProvider provider, RedfishTarget target,
                                 String expectedBoardSerial, GuestServerDetail detail, String logTag) {
        IdentityCheck check = provider.checkIdentity(target, expectedBoardSerial);
        rediscoverWhenUnreachable(check.identity(), detail, logTag);
        return check;
    }

    private void rediscoverWhenUnreachable(BmcIdentity identity, GuestServerDetail detail, String logTag) {
        if (identity != BmcIdentity.UNREACHABLE || detail == null) {
            return;
        }
        Optional<IpAddressVO> found = addressRediscovery.currentAddressOf(detail.getBmcMac());
        if (found.isPresent() && !found.get().equals(detail.getBmcIp())) {
            log.info("[{}] BMC 주소 갱신 {} → {}", logTag,
                    detail.getBmcIp() == null ? "(없음)" : detail.getBmcIp().value(), found.get().value());
            detail.updateBmcIp(found.get());
        }
    }

    /**
     * BMC 에 연결하지 못해 시한이 지났을 때 원장에 적을 사유. 새 주소를 찾아볼 수단이 없었으면 찾지 못했다고 말하지 않는다.
     * 굽기 단계와 설정 단계가 같은 문장을 쓴다.
     */
    public String unreachableDetail(GuestServerDetail detail) {
        boolean searched = detail != null && addressRediscovery.canSearch(detail.getBmcMac());
        return searched ? "BMC 에 닿지 못했고 새 주소도 찾지 못했습니다." : "BMC 에 닿지 못했습니다.";
    }

    /** 신원을 확인하지 못한 까닭에 맞는 사유. 연결하지 못한 것만 {@link #unreachableDetail(GuestServerDetail)} 로 간다. */
    public String unreachableDetail(GuestServerDetail detail, IdentityFailure failure) {
        return failure.detailOr(() -> unreachableDetail(detail));
    }
}
