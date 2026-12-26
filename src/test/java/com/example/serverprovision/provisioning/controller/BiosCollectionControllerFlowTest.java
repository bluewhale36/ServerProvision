package com.example.serverprovision.provisioning.controller;

import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotFoundException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotRetryableException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotStartableException;
import com.example.serverprovision.execution.collection.service.BiosCollectionCommandService;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.global.exception.SaveFailedException;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BIOS 자료 수집의 시작과 재시도의 HTTP 계층(302, 400, 403, 404, 409). 서비스까지만 대역을 쓰고 advice 매핑은 실제로 지난다. */
@WebMvcTest(controllers = BiosCollectionController.class)
class BiosCollectionControllerFlowTest {

    private static final UUID SERVER = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final String START = "/provisioning/server/" + SERVER + "/bios-collection";
    private static final String RETRY = START + "/7/retry";
    private static final String DETAIL = "/provisioning/server/" + SERVER;

    @Autowired MockMvc mvc;
    @MockitoBean BiosCollectionCommandService commandService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @WithMockUser(username = "kim.admin", roles = {"ADMIN", "USER"})
    @DisplayName("시작 302: 서버 상세로 돌아가고, 서비스에 고른 펌웨어와 등급과 사용자 이름을 넘긴다")
    void start() throws Exception {
        mvc.perform(post(START).param("biosId", "47"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(DETAIL));

        verify(commandService).start(eq(SERVER), eq(47L), eq(Set.of(Role.ADMIN, Role.USER)), eq("kim.admin"));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 400: 펌웨어를 고르지 않으면 서비스를 부르지 않고 거절한다")
    void start_missingFirmware() throws Exception {
        mvc.perform(post(START).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        verify(commandService, never()).start(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("시작 403: 사용자 등급. 사유가 본문에 실린다")
    void start_forbidden() throws Exception {
        willThrow(new BiosCollectionForbiddenException()).given(commandService).start(eq(SERVER), eq(47L), any(), any());

        mvc.perform(post(START).param("biosId", "47").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("BIOS 자료 수집은 관리자만 할 수 있습니다."));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 404: 없는 서버와 없는 펌웨어")
    void start_notFound() throws Exception {
        willThrow(new GuestServerNotFoundException(SERVER)).given(commandService).start(eq(SERVER), eq(47L), any(), any());
        mvc.perform(post(START).param("biosId", "47").accept(MediaType.TEXT_HTML)).andExpect(status().isNotFound());

        willThrow(new BiosNotFoundException(null, 99L)).given(commandService).start(eq(SERVER), eq(99L), any(), any());
        mvc.perform(post(START).param("biosId", "99").accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 409: 시작 조건에 걸리면 그 사유가 본문에 실린다")
    void start_notStartable() throws Exception {
        willThrow(new BiosCollectionNotStartableException("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."))
                .given(commandService).start(eq(SERVER), eq(47L), any(), any());

        mvc.perform(post(START).param("biosId", "47").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("시작 500(HF75): 중복이 아닌 저장 실패면 시작하지 못했다는 문장이 본문에 실린다")
    void start_saveFailed() throws Exception {
        willThrow(new SaveFailedException("BIOS 자료 수집을 시작하지 못했습니다.", null))
                .given(commandService).start(eq(SERVER), eq(47L), any(), any());

        mvc.perform(post(START).param("biosId", "47").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value(
                        "BIOS 자료 수집을 시작하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다."));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("재시도 302: 서버 상세로 돌아가고, 서비스에 기록의 번호와 등급을 넘긴다")
    void retry() throws Exception {
        mvc.perform(post(RETRY))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(DETAIL));

        verify(commandService).retry(SERVER, 7L, Set.of(Role.ADMIN, Role.USER));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("재시도 403: 사용자 등급")
    void retry_forbidden() throws Exception {
        willThrow(new BiosCollectionForbiddenException()).given(commandService).retry(eq(SERVER), eq(7L), any());

        mvc.perform(post(RETRY).accept(MediaType.APPLICATION_JSON)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("재시도 404: 그 서버에 없는 기록. 다른 서버의 기록을 가리키는 요청도 여기에 든다")
    void retry_notFound() throws Exception {
        willThrow(new BiosCollectionNotFoundException(SERVER, 7L)).given(commandService).retry(eq(SERVER), eq(7L), any());

        mvc.perform(post(RETRY).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("재시도 409: 재시도할 수 없는 수집. 사유가 본문에 실린다")
    void retry_notRetryable() throws Exception {
        willThrow(new BiosCollectionNotRetryableException("재시도할 수 없는 BIOS 자료 수집입니다."))
                .given(commandService).retry(eq(SERVER), eq(7L), any());

        mvc.perform(post(RETRY).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("재시도할 수 없는 BIOS 자료 수집입니다."));
    }
}
