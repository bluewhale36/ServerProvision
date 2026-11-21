package com.example.serverprovision.provisioning.biossetting.controller;

import java.util.List;

import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;

import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.board.enums.BoardAction;
import com.example.serverprovision.management.board.exception.BoardAccessDeniedException;
import com.example.serverprovision.management.board.exception.BoardModelNotFoundException;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialCommandService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S23-2-1 — BIOS 자료 업로드 · 삭제의 HTTP 계층(2xx · 400 · 403 · 404 · 409). Mocking 은 서비스까지,
 * 컨트롤러 · advice 매핑은 실제로 지난다. 자료 표 렌더는 메인보드 목록 셋째 칸이라 {@code BoardModelMetadataControllerTest} 가 본다.
 */
@WebMvcTest(controllers = BoardBiosMaterialController.class)
class BoardBiosMaterialControllerFlowTest {

    private static final String UPLOAD = "/management/board/5/bios-materials";

    @Autowired MockMvc mvc;
    @MockitoBean BiosMaterialQueryService queryService;
    @MockitoBean BiosMaterialCommandService commandService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "r.json", "application/json", "{}".getBytes());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("추가 화면 GET 200 — 대상 보드 · 종류별 확장자(accept) · 버전 제안 · 목록으로 돌아가는 링크")
    void uploadForm_ok() throws Exception {
        given(queryService.uploadForm(eq(5L), any()))
                .willReturn(new BiosMaterialUploadFormResponse(5L, "Gigabyte MS73-HB1", List.of("F44", "F29")));

        mvc.perform(get("/management/board/5/bios-materials/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<strong>Gigabyte MS73-HB1</strong>")))
                .andExpect(content().string(containsString("value=\"REGISTRY\" data-accept=\".json\"")))
                .andExpect(content().string(containsString("value=\"SETUP_DATA\" data-accept=\".xml\"")))
                .andExpect(content().string(containsString("accept=\".json\"")))
                .andExpect(content().string(containsString("<option value=\"F29\">")))
                .andExpect(content().string(containsString("href=\"/management/board?selectId=5\"")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("추가 화면 GET 403 — 관리자가 아니면(주소 직접 입력의 안전망) · 404 — 휴지통 보드")
    void uploadForm_forbidden_and_missing() throws Exception {
        given(queryService.uploadForm(eq(5L), any())).willThrow(new BoardAccessDeniedException(BoardAction.MATERIAL_MANAGE));
        mvc.perform(get("/management/board/5/bios-materials/new").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.")));

        given(queryService.uploadForm(eq(9L), any())).willThrow(new BoardModelNotFoundException(9L));
        mvc.perform(get("/management/board/9/bios-materials/new")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "ops", roles = "ADMIN")
    @DisplayName("업로드 302 — 그 보드를 고른 목록으로 redirect · flash · 서비스에 종류 · 버전 · 파일 · 권한 · 사용자 이름")
    void upload_ok() throws Exception {
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").param("biosVersion", "F44"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/board?selectId=5"))
                .andExpect(flash().attribute("flashMessage", "BIOS 레지스트리를 올렸습니다."));
        verify(commandService).upload(eq(5L), eq(BiosMaterialKind.REGISTRY), eq("F44"), any(),
                eq(Set.of(Role.ADMIN)), eq("ops"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("업로드 400 — 형식 위반은 그 칸 이름과 문구로(JSON)")
    void upload_format_400() throws Exception {
        willThrow(new BiosMaterialFormatException("BIOS 레지스트리 파일이 아닙니다.", "file"))
                .given(commandService).upload(anyLong(), any(), any(), any(), any(), any());

        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").param("biosVersion", "F44")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("BIOS 레지스트리 파일이 아닙니다.")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("업로드 403 — 관리자가 아니면(BoardAccessDeniedException)")
    void upload_forbidden_403() throws Exception {
        willThrow(new BoardAccessDeniedException(BoardAction.MATERIAL_MANAGE))
                .given(commandService).upload(anyLong(), any(), any(), any(), any(), any());

        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").param("biosVersion", "F44")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("업로드 409 — 같은 버전의 BMC 채집본이 있으면(BiosMaterialConflictException)")
    void upload_conflict_409() throws Exception {
        willThrow(new BiosMaterialConflictException("BMC 에서 받은 자료가 이미 있습니다."))
                .given(commandService).upload(anyLong(), any(), any(), any(), any(), any());

        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").param("biosVersion", "F44")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("BMC 에서 받은 자료가 이미 있습니다.")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("업로드 404 — 휴지통 보드(BoardModelNotFoundException)")
    void upload_missingBoard_404() throws Exception {
        willThrow(new BoardModelNotFoundException(5L))
                .given(commandService).upload(anyLong(), any(), any(), any(), any(), any());
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").param("biosVersion", "F44")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("삭제 302 · 409(채집본) · 404(다른 보드의 id · 모르는 종류 경로)")
    void delete_flows() throws Exception {
        mvc.perform(post("/management/board/5/bios-materials/setup-data/12/delete"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/board?selectId=5"))
                .andExpect(flash().attribute("flashMessage", "BIOS 메뉴 자료를 지웠습니다."));
        verify(commandService).delete(eq(5L), eq(BiosMaterialKind.SETUP_DATA), eq(12L), any());

        willThrow(new BiosMaterialConflictException("BMC 에서 받은 자료는 지울 수 없습니다."))
                .given(commandService).delete(eq(5L), eq(BiosMaterialKind.REGISTRY), eq(11L), any());
        mvc.perform(post("/management/board/5/bios-materials/registry/11/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());

        willThrow(new BiosMaterialNotFoundException(5L, 99L))
                .given(commandService).delete(eq(5L), eq(BiosMaterialKind.REGISTRY), eq(99L), any());
        mvc.perform(post("/management/board/5/bios-materials/registry/99/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());

        mvc.perform(post("/management/board/5/bios-materials/firmware/1/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }
}
