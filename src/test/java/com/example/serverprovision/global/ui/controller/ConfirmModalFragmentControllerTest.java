package com.example.serverprovision.global.ui.controller;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.service.TypedNameVerifier;
import com.example.serverprovision.global.ui.exception.ModalContextNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S5-6-1 — modal lazy-load endpoint 검증. PURGE modalType 1 종 (Phase A 범위).
 *
 * <p>endpoint <code>/ui/confirm-modal/{modalType}?resourceType=...&amp;resourceId=...</code> 가 :
 * <ul>
 *   <li>정상 자원 — 200 + modal fragment HTML 응답 (expected value 포함)</li>
 *   <li>자원 부재 — {@link ModalContextNotFoundException} → 404</li>
 *   <li>잘못된 enum — Spring 의 자동 enum conversion fail → 400</li>
 * </ul>
 */
@WebMvcTest(controllers = ConfirmModalFragmentController.class)
class ConfirmModalFragmentControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    TypedNameVerifier typedNameVerifier;

    @MockitoBean
    JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @DisplayName("PURGE — 정상 자원 → 200 + expected value 포함 fragment")
    void renders_purge_modal_with_expected_value() throws Exception {
        given(typedNameVerifier.resolveExpectedName(eq(ResourceType.BIOS_BUNDLE), eq(5L)))
                .willReturn("R23_MS73-HB1_Uni");

        mvc.perform(get("/ui/confirm-modal/PURGE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("R23_MS73-HB1_Uni")))
                .andExpect(content().string(containsString("data-modal-expected")))
                .andExpect(content().string(containsString("data-modal-typed-input")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    @Test
    @DisplayName("PURGE — 자원 부재 → 404 (ModalContextNotFoundException)")
    void returns_404_for_missing_resource() throws Exception {
        willThrow(new ModalContextNotFoundException(ResourceType.BIOS_BUNDLE, 999L))
                .given(typedNameVerifier).resolveExpectedName(eq(ResourceType.BIOS_BUNDLE), eq(999L));

        mvc.perform(get("/ui/confirm-modal/PURGE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("활성화 확인 창: 자원을 찾지 않고 200 으로 제목과 초록 확인 버튼을 준다")
    void renders_enable_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/ENABLE")
                        .param("resourceType", "OS_IMAGE")
                        .param("resourceId", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h2 class=\"cm-title\">활성화</h2>")))
                .andExpect(content().string(containsString("n-btn-outline-success\" data-modal-confirm>활성화</button>")))
                .andExpect(content().string(containsString("data-modal-message")))
                .andExpect(content().string(containsString("data-modal-active")));
    }

    @Test
    @DisplayName("비활성화 확인 창: 자원을 찾지 않고 200 으로 제목과 중립 확인 버튼을 준다")
    void renders_disable_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/DISABLE")
                        .param("resourceType", "OS_IMAGE")
                        .param("resourceId", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h2 class=\"cm-title\">비활성화</h2>")))
                .andExpect(content().string(containsString("n-btn-outline\" data-modal-confirm>비활성화</button>")))
                .andExpect(content().string(containsString("다시 활성화할 수 있습니다.")));
    }

    @Test
    @DisplayName("MA12 지원 승인 확인 창: 자원을 찾지 않고 200 으로 제목과 초록 확인 버튼을 준다")
    void renders_support_approve_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/SUPPORT_APPROVE")
                        .param("resourceType", "OS_IMAGE")
                        .param("resourceId", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h2 class=\"cm-title\">지원으로 승인</h2>")))
                .andExpect(content().string(containsString("n-btn-outline-success\" data-modal-confirm>지원으로 승인</button>")))
                .andExpect(content().string(containsString("다시 미검증으로 되돌릴 수 있습니다.")));
        then(typedNameVerifier).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("MA12 미검증으로 되돌리기 확인 창: 영향 수 없이 고정 문장 하나와 중립 확인 버튼을 준다")
    void renders_support_revoke_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/SUPPORT_REVOKE")
                        .param("resourceType", "OS_IMAGE")
                        .param("resourceId", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<h2 class=\"cm-title\">미검증으로 되돌리기</h2>")))
                .andExpect(content().string(containsString("n-btn-outline\" data-modal-confirm>미검증으로 되돌리기</button>")))
                .andExpect(content().string(containsString("다시 지원으로 승인하기 전까지 이 메인보드의 서버는 최고 관리자의 검증 개시로만 프로비저닝을 시작할 수 있습니다.")));
        then(typedNameVerifier).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("잘못된 modalType — 400")
    void returns_400_for_unknown_modalType() throws Exception {
        mvc.perform(get("/ui/confirm-modal/UNKNOWN_TYPE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "5"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("잘못된 resourceType — 400")
    void returns_400_for_unknown_resourceType() throws Exception {
        mvc.perform(get("/ui/confirm-modal/PURGE")
                        .param("resourceType", "NOT_A_TYPE")
                        .param("resourceId", "5"))
                .andExpect(status().isBadRequest());
    }

    // ==== S5-6-2 : typed-name 없는 modal 의 lazy-load (자원 lookup 없음) ====

    @Test
    @DisplayName("SOFT_DELETE — 자원 lookup 없이 fragment 응답")
    void renders_soft_delete_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/SOFT_DELETE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-modal-active")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    @Test
    @DisplayName("DEPRECATE — 자원 lookup 없이 fragment 응답")
    void renders_deprecate_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/DEPRECATE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("사용 중단 권고")))
                .andExpect(content().string(containsString("data-modal-active")));
    }

    @Test
    @DisplayName("RESTORE — cascade 라디오 slot 포함 fragment")
    void renders_restore_modal_with_cascade_slot() throws Exception {
        mvc.perform(get("/ui/confirm-modal/RESTORE")
                        .param("resourceType", "BIOS_BUNDLE")
                        .param("resourceId", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-modal-cascade-wrap")))
                .andExpect(content().string(containsString("data-modal-cascade-true")));
    }

    // ==== HF4-1 : 휴지통 보존기간 연장 modal (deprecate modal 차용 오배선 F-2 의 해소) ====

    @Test
    @DisplayName("EXTEND_TTL — 자원 lookup 없이 fragment 응답 (제목 '보존 기간 연장')")
    void renders_extend_ttl_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/EXTEND_TTL")
                        .param("resourceType", "OS_ISO")
                        .param("resourceId", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("보존 기간 연장")))
                .andExpect(content().string(containsString("data-modal-active")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    // ==== R9-3 : reconciliation 드리프트 확인 modal (자원 lookup 없음) ====

    @Test
    @DisplayName("DRIFT_APPLY — 자원 lookup 없이 '드리프트 해결' fragment 응답")
    void renders_drift_apply_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/DRIFT_APPLY")
                        .param("resourceType", "OS_ISO")
                        .param("resourceId", "42"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("드리프트 해결")))
                .andExpect(content().string(containsString("data-modal-active")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    @Test
    @DisplayName("MK4-1 DRIFT_SNOOZE — 자원 lookup 없이 '보관' fragment 응답 (보관 기간 · 사유 입력 포함)")
    void renders_drift_snooze_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/DRIFT_SNOOZE")
                        .param("resourceType", "OS_ISO")
                        .param("resourceId", "42"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("보관")))
                // 사유를 받는 것이 이 기능의 핵심이라 입력 자리가 실제로 렌더되는지 함께 고정한다.
                .andExpect(content().string(containsString("data-snooze-window")))
                .andExpect(content().string(containsString("data-snooze-reason")))
                .andExpect(content().string(containsString("data-modal-active")))
                .andExpect(content().string(containsString("data-modal-confirm")));
    }

    // ==== S5-6-3 : trash-result-modal 의 lazy-load (자원 lookup / param 무관) ====

    @Test
    @DisplayName("TRASH_RESULT — 자원 lookup 없이 결과 안내 fragment 응답")
    void renders_trash_result_modal() throws Exception {
        mvc.perform(get("/ui/confirm-modal/TRASH_RESULT")
                        .param("resourceType", "OS_IMAGE")
                        .param("resourceId", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-modal-title")))
                .andExpect(content().string(containsString("data-modal-message")))
                .andExpect(content().string(containsString("data-modal-hint")));
    }
}
