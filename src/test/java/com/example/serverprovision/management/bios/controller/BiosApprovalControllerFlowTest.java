package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.enums.BiosAction;
import com.example.serverprovision.management.bios.enums.BiosFirmwareApprovalBlock;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosFirmwareApprovalRejectedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalService;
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

/** BIOS 펌웨어 승인과 승인 취소의 HTTP 계층(302, 403, 404, 409). 서비스까지만 대역을 쓰고 advice 매핑은 실제로 지난다. */
@WebMvcTest(controllers = BiosApprovalController.class)
class BiosApprovalControllerFlowTest {

    private static final String APPROVE = "/management/bios/5/bios/7/approval/approve";
    private static final String REVOKE = "/management/bios/5/bios/7/approval/revoke";

    @Autowired MockMvc mvc;
    @MockitoBean BiosFirmwareApprovalService approvalService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    @WithMockUser(username = "root", roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("승인과 승인 취소 302: 그 펌웨어를 고른 목록으로 돌아가고, 서비스에 등급과 사용자 이름을 넘긴다")
    void approveAndRevoke() throws Exception {
        mvc.perform(post(APPROVE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/management/bios?selectId=7"))
                .andExpect(flash().attribute("flashMessage", "승인했습니다."));
        verify(approvalService).approve(eq(5L), eq(7L), eq(Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER)), eq("root"));

        mvc.perform(post(REVOKE))
                .andExpect(redirectedUrl("/management/bios?selectId=7"))
                .andExpect(flash().attribute("flashMessage", "승인을 취소했습니다."));
        verify(approvalService).revoke(eq(5L), eq(7L), any(), eq("root"));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("403: 관리자 등급의 승인과 승인 취소. 이 경로는 펌웨어 수정의 경로 가드에서 빠져 있어 승인의 사유로 답한다")
    void forbidden() throws Exception {
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).approve(eq(5L), eq(7L), any(), any());
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).revoke(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("승인은 최고 관리자만 할 수 있습니다.")));
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급의 요청도 경로 가드에 걸리지 않고 서비스까지 간다(판정은 승인 서비스 한 곳)")
    void userReachesService() throws Exception {
        willThrow(new BiosAccessDeniedException(BiosAction.APPROVAL_CHANGE)).given(approvalService).approve(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("승인은 최고 관리자만 할 수 있습니다.")));
        verify(approvalService).approve(eq(5L), eq(7L), eq(Set.of(Role.USER)), any());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("404: 없는 펌웨어와 다른 보드의 펌웨어를 가리키는 주소")
    void notFound() throws Exception {
        willThrow(new BiosNotFoundException(5L, 7L)).given(approvalService).approve(eq(5L), eq(7L), any(), any());
        willThrow(new BiosNotFoundException(5L, 7L)).given(approvalService).revoke(eq(5L), eq(7L), any(), any());

        mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON)).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("409: 승인 전제 넷(이미 승인, 휴지통, 비활성, 자료)과 미검증 펌웨어의 승인 취소. 본문이 화면 사유와 같다")
    void conflicts() throws Exception {
        for (BiosFirmwareApprovalBlock block : new BiosFirmwareApprovalBlock[]{BiosFirmwareApprovalBlock.ALREADY_APPROVED,
                BiosFirmwareApprovalBlock.TRASHED, BiosFirmwareApprovalBlock.DISABLED, BiosFirmwareApprovalBlock.MATERIALS_MISSING}) {
            willThrow(new BiosFirmwareApprovalRejectedException(block)).given(approvalService).approve(eq(5L), eq(7L), any(), any());
            mvc.perform(post(APPROVE).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isConflict())
                    .andExpect(content().string(containsString(block.message())));
        }
        willThrow(new BiosFirmwareApprovalRejectedException(BiosFirmwareApprovalBlock.NOT_APPROVED))
                .given(approvalService).revoke(eq(5L), eq(7L), any(), any());
        mvc.perform(post(REVOKE).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("승인된 펌웨어만 승인을 취소할 수 있습니다.")));
    }
}
