package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.lifecycle.DeleteIntentRegistry;
import com.example.serverprovision.global.trash.service.TypedNameVerifier;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.management.bios.service.BiosFirmwareFilePolicy;
import com.example.serverprovision.management.bios.service.BiosIntegrityService;
import com.example.serverprovision.management.bios.service.BiosLifecycleService;
import com.example.serverprovision.management.bios.service.BiosNudgeService;
import com.example.serverprovision.management.bios.service.BiosRegistrationService;
import com.example.serverprovision.management.bios.service.BiosService;
import com.example.serverprovision.management.bios.service.BiosUploadIntentService;
import com.example.serverprovision.management.bios.service.BiosVerificationLauncher;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalQueryService;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.management.common.filesystem.service.DirectoryBrowseService;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BIOS 펌웨어의 등급 가드. 등록의 진입로 여덟(올리기 의도, 올리기, 두 확인 창의 진행과 교체와 취소), 수정, 순위,
 * 상태 전환, 등록과 수정 화면이 모두 사용자 등급에게 403 이고 서비스에 닿지 않는다. 판정은 경로에 건 가드라 진입로가 늘어도 빠지지 않는다.
 */
@WebMvcTest(controllers = {BiosUploadController.class, BiosNudgeController.class, BiosLifecycleController.class,
        BiosMetadataController.class, BiosIntegrityController.class})
@WithMockUser(roles = "USER")
class BiosEditGuardFlowTest {

    private static final String DENIED = "BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다.";

    @Autowired MockMvc mvc;
    @MockitoBean BiosService biosService;
    @MockitoBean BiosLifecycleService biosLifecycleService;
    @MockitoBean BiosRegistrationService biosRegistrationService;
    @MockitoBean BiosIntegrityService biosIntegrityService;
    @MockitoBean BiosUploadIntentService biosUploadIntentService;
    @MockitoBean BiosNudgeService biosNudgeService;
    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean BiosVerificationLauncher biosVerificationLauncher;
    @MockitoBean DirectoryBrowseService directoryBrowseService;
    @MockitoBean DeleteIntentRegistry deleteIntentRegistry;
    @MockitoBean BiosFirmwareFilePolicy biosFirmwareFilePolicy;
    @MockitoBean BiosFirmwareApprovalQueryService approvalQueryService;
    @MockitoBean BiosMaterialQueryService materialQueryService;
    @MockitoBean UserPurgeService userPurgeService;
    @MockitoBean TypedNameVerifier typedNameVerifier;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;
    @MockitoBean com.example.serverprovision.management.bios.spi.BiosFirmwareCollectionStatusProvider collectionStatusProvider;

    private void expectDenied(MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(request.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(DENIED)));
    }

    @Test
    @DisplayName("403: 등록의 진입로 여덟. 올리기 의도, 올리기, 내용 중복 확인 창과 메타 중복 확인 창의 진행, 교체, 취소")
    void registrationEntrances() throws Exception {
        expectDenied(post("/management/bios/10/upload-intent"));
        expectDenied(post("/management/bios/10/upload"));
        for (String window : new String[]{"nudge", "intent-nudge"}) {
            for (String action : new String[]{"proceed", "replace", "cancel"}) {
                expectDenied(post("/management/bios/" + window + "/n-1/" + action));
            }
        }
        verifyNoInteractions(biosUploadIntentService, biosRegistrationService, biosNudgeService);
    }

    @Test
    @DisplayName("403: 수정과 순위 변경")
    void editAndRank() throws Exception {
        expectDenied(post("/management/bios/10/bios/7/edit").param("name", "x").param("version", "F32"));
        expectDenied(patch("/management/bios/10/rank").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderedIds\":[7,8]}"));
        verifyNoInteractions(biosService);
    }

    @Test
    @DisplayName("403: 상태 전환 일곱. 활성 전환, 휴지통 이동과 그 의도 확인, 복구, 사용 중단 권고와 해제, 영구 삭제")
    void lifecycle() throws Exception {
        for (String action : new String[]{"toggle", "delete", "delete-intent/t-1", "restore", "deprecate", "undeprecate", "purge"}) {
            expectDenied(post("/management/bios/10/bios/7/" + action));
        }
        verifyNoInteractions(biosLifecycleService, userPurgeService, deleteIntentRegistry);
    }

    @Test
    @DisplayName("403: 등록 화면 둘과 수정 화면을 여는 GET. 열어도 제출이 거절될 화면이라 여는 요청부터 막는다")
    void formScreens() throws Exception {
        expectDenied(get("/management/bios/new"));
        expectDenied(get("/management/bios/10/new"));
        expectDenied(get("/management/bios/10/bios/7/edit"));
        verifyNoInteractions(biosService, boardModelService);
    }

    @Test
    @DisplayName("막지 않는 것: 목록을 여는 GET 과 무결성 다시 검증은 사용자 등급도 된다")
    void listAndVerifyPass() throws Exception {
        given(biosService.findAllGrouped(any())).willReturn(List.of());

        mvc.perform(get("/management/bios")).andExpect(status().isOk());
        mvc.perform(post("/management/bios/10/bios/7/verify").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is2xxSuccessful());
    }
}
