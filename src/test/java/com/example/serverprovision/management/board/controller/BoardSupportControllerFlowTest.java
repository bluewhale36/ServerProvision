package com.example.serverprovision.management.board.controller;

import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.management.board.exception.BoardSupportConflictException;
import com.example.serverprovision.management.board.service.support.BoardSupportCommandService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** S23-2-3 — 지원 승인 · 해제의 HTTP 계층(302 · 403 · 404 · 409). Mocking 은 서비스까지, advice 매핑은 실제로 지난다. */
@WebMvcTest(controllers = BoardSupportController.class)
class BoardSupportControllerFlowTest {

    @Autowired MockMvc mvc;
    @MockitoBean BoardSupportCommandService commandService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @WithMockUser(username = "super", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인 · 해제 302 — 그 보드를 고른 목록으로 · flash · 서비스에 사용자 이름")
    void approveAndRevoke() throws Exception {
        mvc.perform(post("/management/board/5/support/approve"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/board?selectId=5"))
                .andExpect(flash().attribute("flashMessage", "지원으로 승인했습니다."));
        verify(commandService).approve(eq(5L), any(), eq("super"));

        mvc.perform(post("/management/board/5/support/revoke"))
                .andExpect(redirectedUrl("/management/board?selectId=5"))
                .andExpect(flash().attribute("flashMessage", "미검증으로 되돌렸습니다."));
        verify(commandService).revoke(eq(5L), any(), eq("super"));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("403 — 최고 관리자가 아닌 승인 · 해제(BoardAccessDeniedException(SUPPORT_CHANGE))")
    void forbidden() throws Exception {
        willThrow(new BoardAccessDeniedException(BoardAction.SUPPORT_CHANGE)).given(commandService).approve(eq(5L), any(), any());
        willThrow(new BoardAccessDeniedException(BoardAction.SUPPORT_CHANGE)).given(commandService).revoke(eq(5L), any(), any());

        mvc.perform(post("/management/board/5/support/approve").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("지원 상태는 최고 관리자만 바꿀 수 있습니다.")));
        mvc.perform(post("/management/board/5/support/revoke").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("404 — 없는 보드 · 휴지통 보드")
    void notFound() throws Exception {
        willThrow(new BoardModelNotFoundException(9L)).given(commandService).approve(eq(9L), any(), any());
        willThrow(new BoardModelNotFoundException(9L)).given(commandService).revoke(eq(9L), any(), any());

        mvc.perform(post("/management/board/9/support/approve").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        mvc.perform(post("/management/board/9/support/revoke").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("409 — 승인 전제 넷(이미 지원 · 비활성 · 제조사 · 승인된 BIOS 펌웨어)과 해제 이미 미검증(BoardSupportConflictException)")
    void conflicts() throws Exception {
        for (String reason : new String[]{"이미 지원으로 승인된 보드입니다.", "비활성 보드는 지원으로 바꿀 수 없습니다.",
                "이 제조사는 자동 프로비저닝을 지원하지 않습니다.", "승인된 BIOS 펌웨어가 있어야 지원으로 승인할 수 있습니다."}) {
            willThrow(new BoardSupportConflictException(reason)).given(commandService).approve(eq(5L), any(), any());
            mvc.perform(post("/management/board/5/support/approve").accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isConflict())
                    .andExpect(content().string(containsString(reason)));
        }
        willThrow(new BoardSupportConflictException("이미 미검증 상태입니다.")).given(commandService).revoke(eq(5L), any(), any());
        mvc.perform(post("/management/board/5/support/revoke").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("이미 미검증 상태입니다.")));
    }
}
