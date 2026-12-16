package com.example.serverprovision.management.subprogram.controller;

import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.lifecycle.dto.ResourceListQuery;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.management.common.dto.response.IntegrityStatusResponse;
import com.example.serverprovision.management.common.filesystem.service.DirectoryBrowseService;
import com.example.serverprovision.management.subprogram.dto.request.SubprogramUploadIntentRequest;
import com.example.serverprovision.management.subprogram.dto.response.SubprogramResponse;
import com.example.serverprovision.management.subprogram.dto.response.SubprogramUploadIntentResponse;
import com.example.serverprovision.management.subprogram.enums.SubprogramKind;
import com.example.serverprovision.management.subprogram.enums.SubprogramUploadMode;
import com.example.serverprovision.management.subprogram.exception.DuplicateSubprogramVersionException;
import com.example.serverprovision.management.subprogram.exception.SubprogramNotFoundException;
import com.example.serverprovision.management.subprogram.service.SubprogramService;
import com.example.serverprovision.management.subprogram.service.SubprogramUploadIntentService;
import com.example.serverprovision.management.subprogram.service.SubprogramVerificationLauncher;
import com.example.serverprovision.management.subprogram.vo.BoardScope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(controllers = {SubprogramController.class, SubprogramUploadController.class, SubprogramNudgeController.class})
class SubprogramControllerTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;

    @MockitoBean UserPurgeService userPurgeService;   // HF31 — 컨트롤러 의존성(영구 삭제 단일 진입점)
    @MockitoBean SubprogramService subprogramService;
    @MockitoBean com.example.serverprovision.management.subprogram.service.SubprogramLifecycleService subprogramLifecycleService;
    @MockitoBean com.example.serverprovision.management.subprogram.service.SubprogramIntegrityService subprogramIntegrityService;
    @MockitoBean com.example.serverprovision.management.subprogram.service.SubprogramRegistrationService subprogramRegistrationService;
    @MockitoBean SubprogramUploadIntentService subprogramUploadIntentService;
    @MockitoBean com.example.serverprovision.management.subprogram.service.SubprogramNudgeService subprogramNudgeService;
    @MockitoBean SubprogramVerificationLauncher subprogramVerificationLauncher;
    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean DirectoryBrowseService directoryBrowseService;
    @MockitoBean com.example.serverprovision.global.lifecycle.DeleteIntentRegistry deleteIntentRegistry;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @DisplayName("GET /management/subprogram : 페이지 200 + 두 Miller 모델 주입")
    void list_page() throws Exception {
        given(subprogramService.findAllGrouped(SubprogramKind.DRIVER, ResourceListQuery.unfiltered(false))).willReturn(List.of());
        given(subprogramService.findAllGrouped(SubprogramKind.UTILITY, ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/subprogram"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/subprogram/list"));
    }

    // S5-5 — 미러 헤더가 통일 텍스트 사용 + 기존 '드라이버 분류' 어휘 부재.
    @Test
    @DisplayName("GET /management/subprogram — 미러 헤더가 '메인보드 모델' / '드라이버' / '유틸리티' 로 통일 + '드라이버 분류' 부재")
    void miller_headers_use_unified_text() throws Exception {
        given(subprogramService.findAllGrouped(SubprogramKind.DRIVER, ResourceListQuery.unfiltered(false))).willReturn(List.of());
        given(subprogramService.findAllGrouped(SubprogramKind.UTILITY, ResourceListQuery.unfiltered(false))).willReturn(List.of());

        mvc.perform(get("/management/subprogram"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("메인보드 모델")))
                .andExpect(content().string(containsString("드라이버")))
                .andExpect(content().string(containsString("유틸리티")))
                .andExpect(content().string(not(containsString("드라이버 분류"))))
                .andExpect(content().string(not(containsString("유틸리티 분류"))));
    }

    // S8-3 — 조회 띠 하나가 두 Miller 에 걸린다 — '삭제된 항목 포함' 은 페이지에 한 번, 폼 필드로.
    @Test
    @DisplayName("GET /management/subprogram — 조회 띠 1 개(삭제 포함 필드 1 개) + 토글 스크립트 · inline onchange 부재")
    void renders_single_listQueryBar() throws Exception {
        given(subprogramService.findAllGrouped(SubprogramKind.DRIVER, ResourceListQuery.unfiltered(false))).willReturn(List.of());
        given(subprogramService.findAllGrouped(SubprogramKind.UTILITY, ResourceListQuery.unfiltered(false))).willReturn(List.of());

        String body = mvc.perform(get("/management/subprogram"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("include-deleted-toggle"))))
                .andExpect(content().string(not(containsString("onchange=\"window.location"))))
                .andReturn().getResponse().getContentAsString();

        int occurrences = body.split("name=\"includeDeleted\"", -1).length - 1;
        if (occurrences != 1) {
            throw new AssertionError("'삭제된 항목 포함' 필드가 정확히 1 개여야 한다(조회 띠 공유). 실제: " + occurrences);
        }
    }

    @Test
    @DisplayName("GET /new?kind=DRIVER : 신규 폼 렌더")
    void new_form() throws Exception {
        given(boardModelService.findAllGrouped(ResourceListQuery.unfiltered(false))).willReturn(List.of());
        mvc.perform(get("/management/subprogram/new").param("kind", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/subprogram/subprogram-new"));
    }

    @Test
    @DisplayName("POST /{kind}/{boardScope}/upload-intent (정상) : 200 + uploadToken")
    void intent_success() throws Exception {
        var req = new SubprogramUploadIntentRequest("r8169", "/mnt/x", SubprogramUploadMode.FOLDER, 5, 1024L, "1.0", false, null);
        given(subprogramUploadIntentService.issue(eq(SubprogramKind.DRIVER), any(BoardScope.class), any()))
                .willReturn(new SubprogramUploadIntentResponse("tok-1", List.of(), null));

        mvc.perform(post("/management/subprogram/driver/common/upload-intent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.uploadToken").value("tok-1"));
    }

    @Test
    @DisplayName("POST /upload-intent (입력 검증 실패) : 400")
    void intent_validation_400() throws Exception {
        // version 필드를 비워 NotBlank 위반
        String body = """
                {
                  "targetDirectory": "/x",
                  "uploadMode": "FOLDER",
                  "fileCount": 1,
                  "totalBytes": 1,
                  "version": "",
                  "allowCreateDirectory": false
                }
                """;
        mvc.perform(post("/management/subprogram/driver/common/upload-intent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /upload-intent (활성 동일 트리 점유) : 409")
    void intent_conflict_409() throws Exception {
        var req = new SubprogramUploadIntentRequest("r8169", "/mnt/x", SubprogramUploadMode.FOLDER, 5, 1024L, "1.0", false, null);
        willThrow(new DuplicateSubprogramVersionException(SubprogramKind.DRIVER, BoardScope.COMMON, "n", "1.0"))
                .given(subprogramUploadIntentService).issue(any(), any(), any());

        mvc.perform(post("/management/subprogram/driver/common/upload-intent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(req)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("GET /{id} : 상세 200")
    void detail_200() throws Exception {
        given(subprogramService.findSubprogram(7L))
                .willReturn(new SubprogramResponse(
                        7L, SubprogramKind.UTILITY, "유틸리티",
                        null, "raid-cli", "1.0", "/x", null, "OS 무관", java.util.List.of(), "h",
                        1, 100L, "d", IntegrityStatus.ORIGINAL, true, false, false,
                        com.example.serverprovision.global.lifecycle.LifecycleStage.ACTIVE,
                        false, false, false));

        mvc.perform(get("/management/subprogram/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.kind").value("UTILITY"))
                .andExpect(jsonPath("$.boardId").doesNotExist());
    }

    @Test
    @DisplayName("GET /{id} (존재 X) : 404")
    void detail_404() throws Exception {
        willThrow(new SubprogramNotFoundException(99L))
                .given(subprogramService).findSubprogram(99L);

        mvc.perform(get("/management/subprogram/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /{id}/integrity-status : 저장된 status 반환")
    void integrity_status_200() throws Exception {
        given(subprogramIntegrityService.findIntegrityStatus(5L))
                .willReturn(IntegrityStatusResponse.of(5L, IntegrityStatus.ORIGINAL, Instant.parse("2026-04-28T00:00:00Z")));

        mvc.perform(get("/management/subprogram/5/integrity-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrityStatus").value("ORIGINAL"));
    }

    @Test
    @DisplayName("POST /{id}/verify : JobStartResponse")
    void verify_200() throws Exception {
        given(subprogramVerificationLauncher.startVerification(5L)).willReturn("job-1");

        mvc.perform(post("/management/subprogram/5/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value("job-1"));
    }

    @Test
    @DisplayName("POST /{id}/toggle : 호출 후 redirect")
    void toggle_redirect() throws Exception {
        mvc.perform(post("/management/subprogram/3/toggle"))
                .andExpect(status().is3xxRedirection());
    }

    // =========== MK2 WAVE 2 — Intent (단계 A) Nudge 4 시나리오 ===========

    @org.junit.jupiter.api.Nested
    @DisplayName("MK2 WAVE 2 — Intent Nudge")
    class IntentNudge {

        @Test
        @DisplayName("intent : 메타 충돌 → 409 NUDGE_REQUIRED (Driver, common scope)")
        void intentMetaNudge() throws Exception {
            var req = new SubprogramUploadIntentRequest("r8169", "/mnt/x", SubprogramUploadMode.FOLDER, 5, 1024, "1.0.0", false, null);
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            var session = new com.example.serverprovision.management.common.nudge.NudgeSession(
                    nudgeId,
                    com.example.serverprovision.management.common.nudge.NudgeResourceType.SUBPROGRAM,
                    null,
                    List.of(99L),
                    new com.example.serverprovision.management.common.nudge.IntentMetaNudgePayload(java.util.Map.of()),
                    Instant.now(), Instant.now().plusSeconds(300));
            var conflicts = List.of(new com.example.serverprovision.management.common.nudge.dto.NudgeConflictEntry(
                    99L,
                    com.example.serverprovision.global.lifecycle.LifecycleStage.DEPRECATED,
                    "hash", "Realtek-r8169", "1.0.0", "Realtek-r8169", "버전 1.0.0", Instant.now()));
            willThrow(new com.example.serverprovision.management.subprogram.exception.SubprogramNudgeRequiredException(
                    "동일 메타", session, conflicts))
                    .given(subprogramUploadIntentService).issue(eq(SubprogramKind.DRIVER), any(BoardScope.class), any());

            mvc.perform(post("/management/subprogram/DRIVER/common/upload-intent")
                            .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(req)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("NUDGE_REQUIRED"))
                    .andExpect(jsonPath("$.nudgeId").value(nudgeId.toString()))
                    .andExpect(jsonPath("$.conflicts[0].id").value(99));
        }

        @Test
        @DisplayName("intent-nudge proceed : 200 + 새 uploadToken")
        void intentNudgeProceed() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            given(subprogramNudgeService.proceedIntent(eq(nudgeId)))
                    .willReturn(new SubprogramUploadIntentResponse("token-new", List.of(), null));

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/proceed"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.uploadToken").value("token-new"));
        }

        @Test
        @DisplayName("intent-nudge replace : 200 + 새 uploadToken")
        void intentNudgeReplace() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            given(subprogramNudgeService.replaceIntent(eq(nudgeId), eq(99L), any()))
                    .willReturn(new SubprogramUploadIntentResponse("token-after-replace", List.of(), null));

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/replace?targetId=99"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.uploadToken").value("token-after-replace"));
        }

        @Test
        @DisplayName("intent-nudge cancel : 204 NoContent")
        void intentNudgeCancel() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/cancel"))
                    .andExpect(status().isNoContent());
        }
    }

    /* ─────────────────────────── R15-1 변형 표 ─────────────────────────── */

    private static SubprogramResponse driverResponse() {
        return new SubprogramResponse(
                7L, SubprogramKind.DRIVER, "드라이버", 10L, "ASPEED Driver", "1.15.03", "/x",
                com.example.serverprovision.management.os.enums.OSName.WINDOWS_SERVER_2025, "Windows Server",
                java.util.List.of(new com.example.serverprovision.management.subprogram.dto.response.SubprogramVariantResponse(
                        1L, "2025", "WDDM Installer/Win2025.msi",
                        com.example.serverprovision.management.subprogram.enums.InstallEntrypointKind.MSI, null, true)),
                "h", 1, 100L, "d", IntegrityStatus.ORIGINAL, true, false, false,
                com.example.serverprovision.global.lifecycle.LifecycleStage.ACTIVE, false, false, false);
    }

    @Test
    @DisplayName("GET /{id} : osName · osLabel · variants(종류 배지용 entrypointKind)가 JSON 에 실린다")
    void detail_hasOsAndVariants() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());

        mvc.perform(get("/management/subprogram/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.osName").value("WINDOWS_SERVER_2025"))
                .andExpect(jsonPath("$.osLabel").value("Windows Server"))
                .andExpect(jsonPath("$.variants[0].osVersion").value("2025"))
                .andExpect(jsonPath("$.variants[0].entrypointKind").value("MSI"));
    }

    @Test
    @DisplayName("GET /{id}/edit : 폼에 OS 와 변형 행이 채워진다(수정 폼 200)")
    void editForm_prefilled() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());
        given(subprogramService.osVersionSuggestions(any())).willReturn(java.util.List.of("2025", "2022"));

        mvc.perform(get("/management/subprogram/7/edit"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("osNames", "osVersionSuggestions"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("variants[0].entrypointRelativePath")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("WDDM Installer/Win2025.msi")));
    }

    @Test
    @DisplayName("POST /{id}/edit (정상) : OS + 변형 2 행(인덱스 바인딩) → 서비스 update 호출 · 302")
    void edit_withVariants_redirects() throws Exception {
        mvc.perform(post("/management/subprogram/7/edit")
                        .param("name", "ASPEED Driver").param("version", "1.15.03").param("description", "")
                        .param("osName", "WINDOWS_SERVER_2025")
                        .param("variants[0].osVersion", "2025").param("variants[0].entrypointRelativePath", "WDDM Installer/Win2025.msi")
                        .param("variants[0].arguments", "/norestart").param("variants[0].rebootRequired", "true")
                        .param("variants[1].osVersion", "2016").param("variants[1].entrypointRelativePath", "WIN2016/astgrp.inf"))
                .andExpect(status().is3xxRedirection());

        org.mockito.ArgumentCaptor<com.example.serverprovision.management.subprogram.dto.request.SubprogramUpdateRequest> captor =
                org.mockito.ArgumentCaptor.forClass(com.example.serverprovision.management.subprogram.dto.request.SubprogramUpdateRequest.class);
        org.mockito.Mockito.verify(subprogramService).update(eq(7L), captor.capture());
        assertThat(captor.getValue().getOsName()).isEqualTo(com.example.serverprovision.management.os.enums.OSName.WINDOWS_SERVER_2025);
        assertThat(captor.getValue().getVariants()).hasSize(2);
        assertThat(captor.getValue().getVariants().get(0).isRebootRequired()).isTrue();
        assertThat(captor.getValue().getVariants().get(1).getEntrypointRelativePath()).isEqualTo("WIN2016/astgrp.inf");
    }

    @Test
    @DisplayName("S23-1 POST /{id}/edit (400 · 폼 재렌더) : 미지원 OS 상수(CENTOS) → osName 필드 오류 · 서비스 미호출")
    void edit_legacyOsName_rerendersWithFieldError() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());

        mvc.perform(post("/management/subprogram/7/edit")
                        .param("name", "ASPEED Driver").param("version", "1.15.03").param("description", "")
                        .param("osName", "CENTOS"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("subprogramForm", "osName"));
        org.mockito.Mockito.verify(subprogramService, org.mockito.Mockito.never()).update(any(), any());
    }

    @Test
    @DisplayName("S23-1 GET /{id}/edit : 지금 OS 가 미지원 상수면 선택지 맨 앞에 '(미지원)' 으로 남는다(조용히 'OS 무관' 으로 바뀌지 않게)")
    void editForm_keepsLegacyOsVisible() throws Exception {
        SubprogramResponse legacy = new SubprogramResponse(
                7L, SubprogramKind.DRIVER, "드라이버", 10L, "ASPEED Driver", "1.15.03", "/x",
                com.example.serverprovision.management.os.enums.OSName.WINDOWS_SERVER, "Windows Server",
                java.util.List.of(), "h", 1, 100L, "d", IntegrityStatus.ORIGINAL, true, false, false,
                com.example.serverprovision.global.lifecycle.LifecycleStage.ACTIVE, false, false, false);
        given(subprogramService.findSubprogram(7L)).willReturn(legacy);
        given(subprogramService.osVersionSuggestions(any())).willReturn(java.util.List.of());

        mvc.perform(get("/management/subprogram/7/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Windows Server (미지원)")));
    }

    @Test
    @DisplayName("POST /{id}/edit (400 · 폼 재렌더) : 허용되지 않는 진입점 종류 · 같은 버전 + 같은 진입점 중복 → 행 필드 오류 · 서비스 미호출")
    void edit_variantViolations_rerender() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());
        // 규칙 판정의 SSOT 는 서비스(checkVariants) — 컨트롤러는 그 결과를 행 필드 오류로 옮긴다
        given(subprogramService.checkVariants(eq(7L), any())).willReturn(java.util.List.of(
                new com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Finding(0,
                        com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Violation.ENTRYPOINT_KIND),
                new com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Finding(1,
                        com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Violation.ENTRY_DUPLICATE)));

        mvc.perform(post("/management/subprogram/7/edit")
                        .param("name", "ASPEED Driver").param("version", "1.15.03").param("osName", "WINDOWS_SERVER_2025")
                        .param("variants[0].osVersion", "2025").param("variants[0].entrypointRelativePath", "readme.txt")
                        .param("variants[1].osVersion", "2025").param("variants[1].entrypointRelativePath", "a.msi"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/subprogram/subprogram-edit"))
                .andExpect(model().attributeHasFieldErrors("subprogramForm", "variants[0].entrypointRelativePath", "variants[1].entrypointRelativePath"));

        org.mockito.Mockito.verify(subprogramService, org.mockito.Mockito.never()).update(any(), any());
    }

    @Test
    @DisplayName("POST /{id}/edit (400 · direct POST) : osName 이상값 → 바인딩 오류로 폼 재렌더")
    void edit_badOsName_rerender() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());

        mvc.perform(post("/management/subprogram/7/edit")
                        .param("name", "n").param("version", "v").param("osName", "AMIGA_OS"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("subprogramForm", "osName"));
    }

    @Test
    @DisplayName("POST /{id}/edit (400 · 폼 재렌더 · CP5 F-2) : 트리 밖 경로(../)는 500 이 아니라 그 행의 필드 오류로 돌아온다")
    void edit_pathViolation_rerender() throws Exception {
        given(subprogramService.findSubprogram(7L)).willReturn(driverResponse());
        given(subprogramService.checkVariants(eq(7L), any())).willReturn(java.util.List.of(
                new com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Finding(0,
                        com.example.serverprovision.management.subprogram.service.SubprogramVariantRules.Violation.ENTRYPOINT_PATH, "상위 경로(..) 금지")));

        mvc.perform(post("/management/subprogram/7/edit")
                        .param("name", "ASPEED Driver").param("version", "1.15.03").param("osName", "WINDOWS_SERVER_2025")
                        .param("variants[0].osVersion", "2025").param("variants[0].entrypointRelativePath", "../x.msi"))
                .andExpect(status().isOk())
                .andExpect(view().name("management/subprogram/subprogram-edit"))
                .andExpect(model().attributeHasFieldErrors("subprogramForm", "variants[0].entrypointRelativePath"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("상위 경로(..) 금지")));

        org.mockito.Mockito.verify(subprogramService, org.mockito.Mockito.never()).update(any(), any());
    }

    @org.junit.jupiter.api.Nested
    @DisplayName("HF30-2 — 상태별 409 안내 · [기존 영구 삭제 후 등록] 실패 응답")
    class Hf30_2 {

        @Test
        @DisplayName("upload-intent : 같은 정체가 사용 중단 권고 → 409 + 해제 안내 문구")
        void intent_deprecated_409() throws Exception {
            willThrow(com.example.serverprovision.management.subprogram.exception.DuplicateSubprogramVersionException.againstRegistration(com.example.serverprovision.management.subprogram.entity.Subprogram.builder().kind(com.example.serverprovision.management.subprogram.enums.SubprogramKind.DRIVER).name("r8169").version("1.0").isDeprecated(true).isDeleted(false).build()))
                    .given(subprogramUploadIntentService).issue(eq(com.example.serverprovision.management.subprogram.enums.SubprogramKind.DRIVER), any(), any());

            mvc.perform(post("/management/subprogram/driver/common/upload-intent")
                            .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(new com.example.serverprovision.management.subprogram.dto.request.SubprogramUploadIntentRequest("r8169", "/mnt/x", com.example.serverprovision.management.subprogram.enums.SubprogramUploadMode.FOLDER, 5, 1024L, "1.0", false, null))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("사용 중단 권고 상태인 같은 드라이버가 있습니다(r8169 1.0). 목록에서 사용 중단 권고를 해제해야 합니다."))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
        }

        @Test
        @DisplayName("intent-nudge replace : 자원명을 서비스로 넘긴다(자원명 확인은 영구 삭제 경로가 한다)")
        void intentNudgeReplace_passesTypedName() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            given(subprogramNudgeService.replaceIntent(eq(nudgeId), eq(42L), eq("typed")))
                    .willReturn(new com.example.serverprovision.management.subprogram.dto.response.SubprogramUploadIntentResponse("t", List.of(), null));

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/replace?targetId=42&typedName=typed"))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("intent-nudge replace : 후보가 이미 휴지통에 없음 → 409(PurgeTargetNotInTrash)")
        void intentNudgeReplace_notInTrash_409() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            willThrow(new com.example.serverprovision.global.trash.exception.PurgeTargetNotInTrashException())
                    .given(subprogramNudgeService).replaceIntent(eq(nudgeId), eq(42L), any());

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/replace?targetId=42"))
                    .andExpect(status().isConflict());
        }

        @Test
        @DisplayName("intent-nudge replace : 영구 삭제 뒤 등록 실패 → 409 + 영구 삭제 사실과 실패 사유")
        void intentNudgeReplace_registrationFailedAfterPurge_409() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            willThrow(com.example.serverprovision.management.common.nudge.exception.NudgeReplaceRegistrationFailedException
                    .wrapIfUserFacing(new com.example.serverprovision.management.board.exception.BoardModelNotFoundException(1L)))
                    .given(subprogramNudgeService).replaceIntent(eq(nudgeId), eq(42L), any());

            mvc.perform(post("/management/subprogram/intent-nudge/" + nudgeId + "/replace?targetId=42"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("기존 자원은 영구 삭제했지만 새 자원 등록에 실패했습니다. ")));
        }
    }

    @org.junit.jupiter.api.Nested
    @DisplayName("HF30-3 — 업로드 뒤 창 성공 응답 · 목록 선택 복원")
    class Hf30_3 {

        @Test
        @DisplayName("nudge proceed : 일반 등록과 같은 {id, redirect}(D11, 종전 204)")
        void proceed_returnsUploadResponse() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            given(subprogramNudgeService.proceed(nudgeId)).willReturn(41L);

            mvc.perform(post("/management/subprogram/nudge/" + nudgeId + "/proceed"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(41))
                    .andExpect(jsonPath("$.redirect").value("/management/subprogram?selectId=41"));
        }

        @Test
        @DisplayName("nudge replace : 본문의 typedName 을 넘기고 {id, redirect} 를 돌려준다")
        void replace_returnsUploadResponse() throws Exception {
            java.util.UUID nudgeId = java.util.UUID.randomUUID();
            given(subprogramNudgeService.replace(nudgeId, 42L, "drv")).willReturn(43L);

            mvc.perform(post("/management/subprogram/nudge/" + nudgeId + "/replace").param("targetId", "42").param("typedName", "drv"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.redirect").value("/management/subprogram?selectId=43"));
        }

        @Test
        @DisplayName("GET ?selectId= 만 : 서버가 종류와 범위를 찾아 Miller 선택을 복원한다(D11 · D-4)")
        void list_selectIdOnly_resolvesSelection() throws Exception {
            given(subprogramService.findAllGrouped(any(), any())).willReturn(List.of());
            given(subprogramService.findSelection(41L)).willReturn(java.util.Optional.of(
                    new com.example.serverprovision.management.subprogram.dto.response.SubprogramSelectionResponse(SubprogramKind.DRIVER, "10")));

            mvc.perform(get("/management/subprogram").param("selectId", "41"))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("selectKind", SubprogramKind.DRIVER))
                    .andExpect(model().attribute("selectKey", "10"));
        }

        @Test
        @DisplayName("GET ?selectKind 가 있으면 : 요청 값을 그대로 쓴다(조회 없음)")
        void list_withSelectKind_keepsRequest() throws Exception {
            given(subprogramService.findAllGrouped(any(), any())).willReturn(List.of());

            mvc.perform(get("/management/subprogram").param("selectId", "41").param("selectKind", "UTILITY").param("selectKey", "common"))
                    .andExpect(status().isOk())
                    .andExpect(model().attribute("selectKind", SubprogramKind.UTILITY))
                    .andExpect(model().attribute("selectKey", "common"));
            org.mockito.Mockito.verify(subprogramService, org.mockito.Mockito.never()).findSelection(any());
        }
    }

    @Test
    @DisplayName("GET /management/subprogram: Driver 상세 칸은 기본 정보, 상태 정보, 설치 대상, 기타 네 구획이다. 제조사는 이름의 일부라 라벨 안에 남는다")
    void list_detailSectionsAndVendorOutsideLabel() throws Exception {
        given(subprogramService.findAllGrouped(eq(SubprogramKind.DRIVER), any())).willReturn(java.util.List.of(
                new com.example.serverprovision.management.subprogram.dto.response.BoardWithSubprogramListResponse(
                        10L, com.example.serverprovision.management.board.enums.Vendor.GIGABYTE, "Gigabyte", "MS03-CE0", false,
                        java.util.List.of(driverResponse()))));

        mvc.perform(get("/management/subprogram"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*<div class=\"n-section\">기본 정보</div>.*<dt>분류</dt>.*"
                        + "<div class=\"n-section\">상태 정보</div>.*<dt>활성 상태</dt>.*"
                        + "<div class=\"n-section\">설치 대상</div>.*<dt>OS</dt>.*<dt>변형</dt>.*"
                        + "<div class=\"n-section\">기타</div>.*<dt>저장 디렉토리</dt>.*<dt>크기</dt>.*")))
                // 제조사는 표지가 아니라 이름의 일부라 라벨 안에 남는다. 칸이 좁으면 제조사가 먼저 잘리고 모델명이 남는다
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*<span>MS03-CE0</span>\\s*<span class=\"n-note\">Gigabyte</span>\\s*</span>.*")))
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern("(?s).*data-confirm-toggle=\"(enable|disable)\" data-resource-label=\"드라이버 &#39;ASPEED Driver&#39;\".*")))
                // 크기는 한 span 이다. dd 의 flex 간격이 숫자와 '개' 사이를 벌리지 않는다
                .andExpect(content().string(containsString("<dd><span>파일 1개, 100바이트</span></dd>")));
    }
}
