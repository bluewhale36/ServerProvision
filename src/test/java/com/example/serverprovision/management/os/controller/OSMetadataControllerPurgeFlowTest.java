package com.example.serverprovision.management.os.controller;

import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.management.common.filesystem.service.DirectoryBrowseService;
import com.example.serverprovision.management.os.service.OSNudgeService;
import com.example.serverprovision.management.os.service.comps.CompsExtractionLauncher;
import com.example.serverprovision.management.os.service.iso.IsoRegistrationLauncher;
import com.example.serverprovision.management.os.service.iso.IsoUploadIntentService;
import com.example.serverprovision.management.os.service.iso.IsoVerificationLauncher;
import com.example.serverprovision.management.os.service.metadata.OSMetadataService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S5-2-2 — OS / ISO 영구 삭제 (purge) 의 typed-name 검증 흐름 통합 테스트.
 *
 * <p>4 시나리오 — OS 일치 / 불일치, ISO 일치 / 불일치.</p>
 */
@WebMvcTest(controllers = { OSMetadataController.class, IsoLifecycleController.class })
class OSMetadataControllerPurgeFlowTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.example.serverprovision.global.trash.service.TypedNameVerifier typedNameVerifier;

    @Autowired MockMvc mvc;

    @MockitoBean OSMetadataService osMetadataService;
    @MockitoBean UserPurgeService userPurgeService;   // HF31 — 영구 삭제 단일 진입점
    @MockitoBean com.example.serverprovision.management.os.service.metadata.OSMetadataLifecycleService osMetadataLifecycleService;
    @MockitoBean com.example.serverprovision.management.os.service.iso.IsoLifecycleService isoLifecycleService;
    @MockitoBean OSNudgeService osNudgeService;
    @MockitoBean CompsExtractionLauncher compsExtractionLauncher;
    @MockitoBean IsoUploadIntentService isoUploadIntentService;
    @MockitoBean IsoVerificationLauncher isoVerificationLauncher;
    @MockitoBean IsoRegistrationLauncher isoRegistrationLauncher;
    @MockitoBean DirectoryBrowseService directoryBrowseService;
    @MockitoBean com.example.serverprovision.global.lifecycle.DeleteIntentRegistry deleteIntentRegistry;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @DisplayName("OS purge — typedName 일치 → 302 redirect, includeDeleted 보존")
    void purgeOs_typedNameMatches_returns302() throws Exception {
        willDoNothing().given(userPurgeService)
                .purge(eq(ResourceType.OS_IMAGE), eq(1L), eq("Rocky Linux 9.6"));

        mvc.perform(post("/management/os/1/purge").param("typedName", "Rocky Linux 9.6"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/os?includeDeleted=true"));
    }

    @Test
    @DisplayName("OS purge — typedName 불일치 → 400 (TypedNameMismatchException)")
    void purgeOs_typedNameMismatch_returns400() throws Exception {
        willThrow(new TypedNameMismatchException("Rocky Linux 9.6", "wrong"))
                .given(userPurgeService)
                .purge(eq(ResourceType.OS_IMAGE), eq(1L), eq("wrong"));

        mvc.perform(post("/management/os/1/purge").param("typedName", "wrong"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("ISO purge — typedName 일치 → 302 redirect, selectId 보존")
    void purgeIso_typedNameMatches_returns302() throws Exception {
        willDoNothing().given(userPurgeService)
                .purge(eq(ResourceType.OS_ISO), eq(7L), eq("Rocky Linux 9.6 dvd.iso"));

        mvc.perform(post("/management/os/1/iso/7/purge")
                        .param("typedName", "Rocky Linux 9.6 dvd.iso"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/management/os?selectId=1"));
    }

    @Test
    @DisplayName("ISO purge — typedName 불일치 → 400")
    void purgeIso_typedNameMismatch_returns400() throws Exception {
        willThrow(new TypedNameMismatchException("Rocky Linux 9.6 dvd.iso", "x"))
                .given(userPurgeService)
                .purge(eq(ResourceType.OS_ISO), eq(7L), eq("x"));

        mvc.perform(post("/management/os/1/iso/7/purge").param("typedName", "x"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST delete(409) : 진행 중인 프로비저닝이 쓰는 자원은 화면을 거치지 않은 요청도 같은 사유로 거절된다(HF74)")
    void delete_whileRunning_409() throws Exception {
        String reason = "이 자원을 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";
        org.mockito.BDDMockito.willThrow(new com.example.serverprovision.global.lifecycle.exception.ResourceInUseException(reason)).given(osMetadataLifecycleService).softDelete(5L);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/management/os/5/delete")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
        org.mockito.BDDMockito.willThrow(new com.example.serverprovision.global.lifecycle.exception.ResourceInUseException(reason)).given(isoLifecycleService).softDelete(5L);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/management/os/3/iso/5/delete")
                        .accept(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value(reason));
    }
}
