package com.example.serverprovision.maintenance.reconciliation.enums;

import com.example.serverprovision.global.marker.DriftKind;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 드리프트 해결의 등급 표(HF67). 서버의 403 과 화면의 비활성 사유가 이 표 하나를 읽는다. */
class DriftActionTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);

    @Test
    @DisplayName("등급이 필요한 종류는 내용 변경과 마커 서명 불일치 둘이다. 나머지 종류는 등급을 보지 않는다")
    void requiredFor() {
        assertThat(DriftAction.requiredFor(DriftKind.HASH_MISMATCH)).contains(DriftAction.ACCEPT_CONTENT);
        assertThat(DriftAction.requiredFor(DriftKind.SIGNATURE_INVALID)).contains(DriftAction.REISSUE_SIGNATURE);
        assertThat(DriftAction.requiredFor(DriftKind.PATH_DRIFT)).isEmpty();
    }

    @Test
    @DisplayName("관리자 등급: 두 종류가 막히고 사유는 동작마다 다르다. 등급이 없는 요청도 막힌다")
    void deniedForAdmin() {
        assertThat(DriftAction.deniedFor(DriftKind.SIGNATURE_INVALID, ADMIN)).contains(DriftAction.REISSUE_SIGNATURE);
        assertThat(DriftAction.deniedFor(DriftKind.SIGNATURE_INVALID, null)).contains(DriftAction.REISSUE_SIGNATURE);
        assertThat(DriftAction.deniedFor(DriftKind.PATH_DRIFT, ADMIN)).isEmpty();
        assertThat(DriftAction.blockReasons(ADMIN)).isEqualTo(Map.of(
                DriftKind.HASH_MISMATCH, "내용 변경 수용은 최고 관리자만 할 수 있습니다.",
                DriftKind.SIGNATURE_INVALID, "마커 서명 재발급은 최고 관리자만 할 수 있습니다."));
    }

    @Test
    @DisplayName("최고 관리자: 막히는 종류가 없다")
    void nothingDeniedForSuperAdmin() {
        assertThat(DriftAction.deniedFor(DriftKind.SIGNATURE_INVALID, SUPER)).isEmpty();
        assertThat(DriftAction.deniedFor(DriftKind.HASH_MISMATCH, SUPER)).isEmpty();
        assertThat(DriftAction.blockReasons(SUPER)).isEmpty();
    }
}
