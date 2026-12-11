package com.example.serverprovision.provisioning.biossetting.controller;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.exception.ApprovedBiosLockedException;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialUploadFormResponse;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialConflictException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialFormatException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialCommandService;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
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
import static org.hamcrest.Matchers.not;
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
 * BIOS 자료 올리기와 지우기의 HTTP 계층(2xx, 400, 403, 404, 409). 서비스까지만 대역을 쓰고 컨트롤러와 advice 매핑은 실제로 지난다.
 * 자료 필드의 렌더는 BIOS 펌웨어 목록 셋째 칸이라 {@code BiosFirmwareApprovalScreenFlowTest} 가 본다.
 */
@WebMvcTest(controllers = BiosMaterialController.class)
class BiosMaterialControllerFlowTest {

    private static final String UPLOAD = "/management/bios/5/bios/7/materials";
    private static final String LIST = "/management/bios?selectId=7";

    @Autowired MockMvc mvc;
    @MockitoBean BiosMaterialQueryService queryService;
    @MockitoBean BiosMaterialCommandService commandService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "r.json", "application/json", "{}".getBytes());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("올리기 화면 GET 200: 대상 펌웨어, 종류별 확장자, 목록으로 돌아가는 링크가 있고 버전 입력 칸은 없다")
    void uploadForm_ok() throws Exception {
        given(queryService.uploadForm(eq(5L), eq(7L), any()))
                .willReturn(new BiosMaterialUploadFormResponse(5L, 7L, "Gigabyte MS04-CE0 F31"));

        mvc.perform(get(UPLOAD + "/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<strong>Gigabyte MS04-CE0 F31</strong>")))
                .andExpect(content().string(containsString("value=\"REGISTRY\" data-accept=\".json\"")))
                .andExpect(content().string(containsString("value=\"SETUP_DATA\" data-accept=\".xml\"")))
                .andExpect(content().string(containsString("속성 JSON (.json)")))
                .andExpect(content().string(containsString("action=\"" + UPLOAD + "\"")))
                .andExpect(content().string(containsString("href=\"" + LIST + "\"")))
                .andExpect(content().string(not(containsString("name=\"biosVersion\""))));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("올리기 화면 GET 403: 사용자 등급이 주소를 직접 넣었을 때. 404: 휴지통이거나 다른 보드의 펌웨어")
    void uploadForm_forbidden_and_missing() throws Exception {
        given(queryService.uploadForm(eq(5L), eq(7L), any())).willThrow(new BiosAccessDeniedException(BiosAction.MATERIAL_MANAGE));
        mvc.perform(get(UPLOAD + "/new").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.")));

        given(queryService.uploadForm(eq(5L), eq(9L), any())).willThrow(new BiosNotFoundException(5L, 9L));
        mvc.perform(get("/management/bios/5/bios/9/materials/new")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("올리기 화면 GET 409: 승인된 펌웨어의 주소를 직접 넣었을 때. 버튼의 잠금 사유와 같은 문장으로 답한다")
    void uploadForm_approvedLocked_409() throws Exception {
        given(queryService.uploadForm(eq(5L), eq(7L), any())).willThrow(new ApprovedBiosLockedException());

        mvc.perform(get(UPLOAD + "/new").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.")));
    }

    @Test
    @WithMockUser(username = "ops", roles = "ADMIN")
    @DisplayName("올리기 302: 그 펌웨어를 고른 목록으로 돌아가고, 서비스에 종류와 파일, 등급, 사용자 이름을 넘긴다")
    void upload_ok() throws Exception {
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(LIST))
                .andExpect(flash().attribute("flashMessage", "속성 JSON 을 올렸습니다."));
        verify(commandService).upload(eq(5L), eq(7L), eq(BiosMaterialKind.REGISTRY), any(), eq(Set.of(Role.ADMIN)), eq("ops"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("올리기 400: 형식이 틀리면 그 칸 이름과 문구로 답한다")
    void upload_format_400() throws Exception {
        willThrow(new BiosMaterialFormatException("속성 JSON 파일이 아닙니다.", "file"))
                .given(commandService).upload(anyLong(), anyLong(), any(), any(), any(), any());

        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("속성 JSON 파일이 아닙니다.")))
                .andExpect(content().string(containsString("\"file\"")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("올리기 403: 사용자 등급. 이 경로는 펌웨어 수정의 경로 가드에서 빠져 있어 자료의 사유로 답한다")
    void upload_forbidden_403() throws Exception {
        willThrow(new BiosAccessDeniedException(BiosAction.MATERIAL_MANAGE))
                .given(commandService).upload(anyLong(), anyLong(), any(), any(), any(), any());

        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("BIOS 자료는 관리자만 올리거나 지울 수 있습니다.")));
        verify(commandService).upload(eq(5L), eq(7L), eq(BiosMaterialKind.REGISTRY), any(), eq(Set.of(Role.USER)), any());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("올리기 409: 승인된 펌웨어의 자료 교체(ApprovedBiosLockedException)와 BMC 에서 받은 자료가 있는 경우")
    void upload_conflict_409() throws Exception {
        willThrow(new ApprovedBiosLockedException())
                .given(commandService).upload(anyLong(), anyLong(), any(), any(), any(), any());
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.")));

        willThrow(new BiosMaterialConflictException("BMC 에서 받은 자료가 이미 있습니다."))
                .given(commandService).upload(anyLong(), anyLong(), any(), any(), any(), any());
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("BMC 에서 받은 자료가 이미 있습니다.")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("올리기 404: 다른 보드의 펌웨어를 가리키는 주소와 휴지통 펌웨어")
    void upload_missingFirmware_404() throws Exception {
        willThrow(new BiosNotFoundException(5L, 7L))
                .given(commandService).upload(anyLong(), anyLong(), any(), any(), any(), any());
        mvc.perform(multipart(UPLOAD).file(file()).param("kind", "REGISTRY").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("지우기 302, 409(승인 잠금), 404(자료 없음, 모르는 종류 경로)")
    void delete_flows() throws Exception {
        mvc.perform(post(UPLOAD + "/setup-data/delete"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(LIST))
                .andExpect(flash().attribute("flashMessage", "메뉴 XML 을 지웠습니다."));
        verify(commandService).delete(eq(5L), eq(7L), eq(BiosMaterialKind.SETUP_DATA), any());

        willThrow(new ApprovedBiosLockedException())
                .given(commandService).delete(eq(5L), eq(7L), eq(BiosMaterialKind.REGISTRY), any());
        mvc.perform(post(UPLOAD + "/registry/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.")));

        willThrow(new BiosMaterialNotFoundException())
                .given(commandService).delete(eq(5L), eq(8L), eq(BiosMaterialKind.REGISTRY), any());
        mvc.perform(post("/management/bios/5/bios/8/materials/registry/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());

        mvc.perform(post(UPLOAD + "/firmware/delete").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }
}
