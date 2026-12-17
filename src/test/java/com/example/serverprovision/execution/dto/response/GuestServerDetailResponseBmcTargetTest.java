package com.example.serverprovision.execution.dto.response;

import com.example.serverprovision.execution.enums.DiscoveryStage;
import com.example.serverprovision.execution.enums.GuestServerStatus;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.vo.IpAddressVO;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 상세 응답이 만드는 BMC 조작 대상과, 그 대상으로 정하는 [재시도 후 전원 켜기] 의 노출 판정. */
class GuestServerDetailResponseBmcTargetTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 17, 10, 0);

    private static GuestServerDetailResponse.Inventory inventory(String bmcIp, String boardSerial) {
        return new GuestServerDetailResponse.Inventory(Vendor.GIGABYTE, 3L, "MS73-HB1-000", boardSerial,
                DiscoveryStage.DIAGNOSTIC_ENRICHED, null, null,
                bmcIp == null ? null : IpAddressVO.of(bmcIp), null, null, List.of());
    }

    private static GuestServerDetailResponse.Progress failed(boolean retryable, boolean retryBootBlocked) {
        return new GuestServerDetailResponse.Progress(ProvisioningPhase.OS_INSTALLING, AT, AT.minusHours(1), AT,
                ProvisioningPhaseStep.OS_INSTALLING, null, false, false, retryable, null, false, retryBootBlocked, null);
    }

    private static GuestServerDetailResponse server(GuestServerDetailResponse.Inventory inventory,
                                                    GuestServerDetailResponse.Progress progress) {
        return new GuestServerDetailResponse(UUID.randomUUID(), "web-01", "RE2108", "RE2108X", UUID.randomUUID(),
                "464331aabbcc", null, "memo", GuestServerStatus.FAILED, null, AT, AT, null, inventory, List.of(),
                progress, null, null, null, null, null, List.of(), List.of());
    }

    @Test
    @DisplayName("대상: BMC 주소는 문자열로 풀고 보드 시리얼은 그대로 싣는다")
    void target_carriesAddressAndSerial() {
        RedfishTarget target = server(inventory("192.0.2.10", "BOARD-SERIAL-A"), null).redfishTarget();

        assertThat(target).isEqualTo(new RedfishTarget("192.0.2.10", "BOARD-SERIAL-A"));
        assertThat(target.identityCheckable()).isTrue();
    }

    @Test
    @DisplayName("대상: 인벤토리가 없거나 BMC 주소가 없으면 BMC 미검출이다")
    void target_withoutBmc() {
        assertThat(server(null, null).redfishTarget()).isEqualTo(new RedfishTarget(null, null));
        RedfishTarget noBmc = server(inventory(null, "BOARD-SERIAL-A"), null).redfishTarget();
        assertThat(noBmc.bmcDetected()).isFalse();
        assertThat(noBmc.identityCheckable()).isFalse();
    }

    @Test
    @DisplayName("대상: BMC 는 있는데 보드 시리얼이 없거나 공백이면 신원을 대조할 수 없다")
    void target_bmcWithoutSerial() {
        assertThat(server(inventory("192.0.2.10", null), null).redfishTarget().identityCheckable()).isFalse();
        assertThat(server(inventory("192.0.2.10", " "), null).redfishTarget().identityCheckable()).isFalse();
        assertThat(server(inventory("192.0.2.10", null), null).redfishTarget().bmcDetected()).isTrue();
    }

    @Test
    @DisplayName("상태 조회를 막는 사유: BMC 는 있는데 보드 시리얼이 없을 때만 있다")
    void powerQueryBlockReason() {
        assertThat(server(inventory("192.0.2.10", null), null).powerQueryBlockReason())
                .isEqualTo("보드 시리얼이 없어 BMC 신원을 확인할 수 없습니다.");
        assertThat(server(inventory("192.0.2.10", "BOARD-SERIAL-A"), null).powerQueryBlockReason()).isNull();
        assertThat(server(inventory(null, null), null).powerQueryBlockReason()).isNull();
        assertThat(server(null, null).powerQueryBlockReason()).isNull();
    }

    @Test
    @DisplayName("재시도 후 전원 켜기: 재시도할 수 있고 막히지 않았고 신원을 대조할 수 있을 때만 낸다")
    void retryBootOffered() {
        GuestServerDetailResponse.Inventory checkable = inventory("192.0.2.10", "BOARD-SERIAL-A");

        assertThat(server(checkable, failed(true, false)).retryBootOffered()).isTrue();
        assertThat(server(checkable, failed(false, false)).retryBootOffered()).isFalse();
        assertThat(server(checkable, failed(true, true)).retryBootOffered()).isFalse();
        assertThat(server(inventory("192.0.2.10", null), failed(true, false)).retryBootOffered()).isFalse();
        assertThat(server(inventory(null, "BOARD-SERIAL-A"), failed(true, false)).retryBootOffered()).isFalse();
        assertThat(server(checkable, null).retryBootOffered()).isFalse();
    }
}
