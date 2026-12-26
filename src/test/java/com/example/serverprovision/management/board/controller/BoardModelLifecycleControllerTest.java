package com.example.serverprovision.management.board.controller;

import org.springframework.security.test.context.support.WithMockUser;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.exception.DuplicateBoardModelException;
import com.example.serverprovision.management.board.exception.IllegalBoardModelStateException;
import com.example.serverprovision.management.board.service.metadata.BoardModelLifecycleService;
import com.example.serverprovision.management.common.dto.response.RestoreResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R3-2 — {@link BoardModelLifecycleController} 통합 테스트 (lifecycle 상태 전이 :
 * toggle / delete / restore / purge / deprecate / undeprecate).
 *
 * <p>fat {@code BoardModelController} 3분할 후의 회귀 안전망. 기존
 * {@code BoardModelControllerPurgeFlowTest} 의 purge typed-name 시나리오 +
 * {@code BoardModelControllerRestoreFlowTest} 의 restore cascade 변이 시나리오를 흡수했다.</p>
 *
 * <p>Mocking 은 {@link BoardModelLifecycleService} 단까지만. controller 의 redirect +
 * {@code @ControllerAdvice} 의 예외 → status 매핑은 실제로 실행된다.</p>
 *
 * <p>시나리오 13 : 성공 9 (toggle / restore×3 / deprecate / undeprecate / delete / purge + restore cascade=true)
 * + 400 1 (purge typed-name 불일치) + 404 1 (없는 id toggle) + 409 3 (lifecycle invariant / restore 충돌 /
 * restore 충돌 JSON 채널 = HF-5).</p>
 */
@WebMvcTest(controllers = BoardModelLifecycleController.class)
@WithMockUser(roles = "ADMIN")   // BIOS 펌웨어와 메인보드의 상태 변경은 관리자 이상이다(경로 가드)
class BoardModelLifecycleControllerTest {

    @Autowired MockMvc mvc;

    @MockitoBean BoardModelLifecycleService boardModelService;
    @MockitoBean UserPurgeService userPurgeService;   // HF31 — 영구 삭제 단일 진입점
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    // ==== 성공 2xx ====================================================

    @Test
    @DisplayName("POST /{id}/toggle — 302 redirect (selectId 보존)")
    void toggle_returns302() throws Exception {
        willDoNothing().given(boardModelService).toggleEnabled(eq(3L));

        mvc.perform(post("/management/board/3/toggle"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?selectId=3"));
    }

    @Test
    @DisplayName("POST /{id}/deprecate — 302 redirect (selectId 보존)")
    void deprecate_returns302() throws Exception {
        willDoNothing().given(boardModelService).deprecate(eq(3L));

        mvc.perform(post("/management/board/3/deprecate"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?selectId=3"));
    }

    @Test
    @DisplayName("POST /{id}/undeprecate — 302 redirect (selectId 보존)")
    void undeprecate_returns302() throws Exception {
        willDoNothing().given(boardModelService).undeprecate(eq(3L));

        mvc.perform(post("/management/board/3/undeprecate"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?selectId=3"));
    }

    @Test
    @DisplayName("POST /{id}/delete — 302 redirect (목록으로, 선택 복원 없음)")
    void delete_returns302() throws Exception {
        willDoNothing().given(boardModelService).softDelete(eq(3L));

        mvc.perform(post("/management/board/3/delete"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board"));
    }

    @Test
    @DisplayName("POST /{id}/purge — typedName 일치 → 302 redirect (includeDeleted 보존)")
    void purge_typedNameMatches_returns302() throws Exception {
        willDoNothing().given(userPurgeService)
                .purge(eq(ResourceType.BOARD_MODEL), eq(3L), eq("Asus P13R-E"));

        mvc.perform(post("/management/board/3/purge").param("typedName", "Asus P13R-E"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?includeDeleted=true"));
    }

    // ── restore cascade 변이 (기존 RestoreFlowTest 흡수) ──────────────

    @Test
    @DisplayName("POST /{id}/restore cascade=true — 하위 BIOS/BMC 복구 → 302 redirect")
    void restore_cascadeTrue_returns302() throws Exception {
        given(boardModelService.restore(eq(3L), eq(true))).willReturn(new RestoreResponse(2));

        mvc.perform(post("/management/board/3/restore").param("cascade", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/board?selectId=3"));
    }

    @Test
    @DisplayName("POST /{id}/restore cascade=false — 부모만 복구 → 302 redirect")
    void restore_cascadeFalse_returns302() throws Exception {
        given(boardModelService.restore(eq(3L), eq(false))).willReturn(RestoreResponse.none());

        mvc.perform(post("/management/board/3/restore").param("cascade", "false"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("POST /{id}/restore — cascade 파라미터 누락 시 default false → 302 redirect")
    void restore_noCascadeParam_defaultsFalse() throws Exception {
        given(boardModelService.restore(eq(3L), eq(false))).willReturn(RestoreResponse.none());

        mvc.perform(post("/management/board/3/restore"))
                .andExpect(status().is3xxRedirection());
    }

    // ==== 400 — purge typed-name 불일치 (기존 PurgeFlowTest 흡수) ======

    @Test
    @DisplayName("POST /{id}/purge — typedName 불일치 → TypedNameMismatch 400 (advice)")
    void purge_typedNameMismatch_returns400() throws Exception {
        willThrow(new TypedNameMismatchException("Asus P13R-E", "wrong"))
                .given(userPurgeService)
                .purge(eq(ResourceType.BOARD_MODEL), eq(3L), eq("wrong"));

        mvc.perform(post("/management/board/3/purge").param("typedName", "wrong"))
                .andExpect(status().isBadRequest());
    }

    // ==== 404 ========================================================

    @Test
    @DisplayName("POST /{id}/toggle — 없는 id → BoardModelNotFound 404 (advice)")
    void toggle_notFound_returns404() throws Exception {
        willThrow(new BoardModelNotFoundException(999L))
                .given(boardModelService).toggleEnabled(eq(999L));

        mvc.perform(post("/management/board/999/toggle"))
                .andExpect(status().isNotFound());
    }

    // ==== 409 ========================================================

    @Test
    @DisplayName("HF26 POST /{id}/purge — 서버 기록 · 템플릿이 남은 보드 direct POST → 409 + 남은 항목을 적은 사유")
    void purge_referencesRemain_returns409WithReason() throws Exception {
        String reason = "이 메인보드 모델을 참조하는 다음 항목이 남아 있어 영구 삭제할 수 없습니다: 등록된 서버 2 대, BIOS 세팅 템플릿 1 개.";
        willThrow(new IllegalBoardModelStateException(reason))
                .given(userPurgeService).purge(eq(ResourceType.BOARD_MODEL), eq(3L), eq("Asus P13R-E"));

        mvc.perform(post("/management/board/3/purge").param("typedName", "Asus P13R-E")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("POST /{id}/restore — 이미 활성/부재 → IllegalBoardModelState 409 (advice)")
    void restore_illegalState_returns409() throws Exception {
        willThrow(new IllegalBoardModelStateException("이미 활성 상태이거나 존재하지 않는 메인보드 모델입니다. id=3"))
                .given(boardModelService).restore(eq(3L), eq(false));

        mvc.perform(post("/management/board/3/restore"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /{id}/restore cascade=true — 활성 (vendor, modelName) 충돌 → Duplicate 409 (advice)")
    void restore_cascade_duplicate_returns409() throws Exception {
        willThrow(new DuplicateBoardModelException(Vendor.GIGABYTE, "P13R-E"))
                .given(boardModelService).restore(eq(3L), eq(true));

        mvc.perform(post("/management/board/3/restore").param("cascade", "true"))
                .andExpect(status().isConflict());
    }

    /**
     * HF-5 — board restore 폼이 {@code data-async-submit} 으로 XHR(Accept: application/json)
     * 제출되면, 활성 (vendor, modelName) 충돌 시 409 가 {@code ApiExceptionHandler.handleFieldBoundConflict}
     * (produces=application/json)로 라우팅되어 JSON 바디를 돌려줌을 단언한다. 이 JSON 의 message 가
     * 프론트 {@code ErrorModal} 에 먹이는 입력 — 전체페이지 error.html 이탈이 아니라 inline 모달로 수렴하는
     * async 경로의 전제를 회귀 가드로 고정. (DuplicateBoardModelException → FieldBoundConflictException.)
     */
    @Test
    @DisplayName("POST /{id}/restore — Accept: application/json + 활성 (vendor, modelName) 충돌 → 409 + JSON message (HF-5 async 채널)")
    void restore_duplicate_xhr_returns409Json() throws Exception {
        willThrow(new DuplicateBoardModelException(Vendor.GIGABYTE, "P13R-E"))
                .given(boardModelService).restore(eq(3L), eq(false));

        mvc.perform(post("/management/board/3/restore").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @DisplayName("HF79 POST /{id}/toggle — 다른 요청이 같은 행을 먼저 고쳤으면 409 + 겹친 수정 안내 (낙관적 잠금 실매핑)")
    void toggle_optimisticLock_returns409WithSharedSentence() throws Exception {
        willThrow(new org.springframework.orm.ObjectOptimisticLockingFailureException("BoardModel", 3L))
                .given(boardModelService).toggleEnabled(eq(3L));

        mvc.perform(post("/management/board/3/toggle"))
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        com.example.serverprovision.global.exception.UserFacingMessage.CONCURRENT_MODIFICATION)))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("BoardModel"))));
    }

    @Test
    @DisplayName("POST delete(409) : 진행 중인 프로비저닝이 쓰는 자원은 화면을 거치지 않은 요청도 같은 사유로 거절된다(HF74)")
    void delete_whileRunning_409() throws Exception {
        String reason = "이 자원을 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        org.mockito.BDDMockito.willThrow(new com.example.serverprovision.global.lifecycle.exception.ResourceInUseException(reason)).given(boardModelService).softDelete(5L);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/management/board/5/delete")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }
}
