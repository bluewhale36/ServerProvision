package com.example.serverprovision.management.bios.controller;

import com.example.serverprovision.global.lifecycle.LifecycleStage;
import com.example.serverprovision.global.marker.IntegrityStatus;
import com.example.serverprovision.management.bios.dto.response.BiosFirmwareApprovalResponse;
import com.example.serverprovision.management.bios.dto.response.BiosResponse;
import com.example.serverprovision.management.bios.dto.response.BoardWithBiosListResponse;
import com.example.serverprovision.management.bios.service.BiosFirmwareFilePolicy;
import com.example.serverprovision.management.bios.service.BiosService;
import com.example.serverprovision.management.bios.service.approval.BiosFirmwareApprovalQueryService;
import com.example.serverprovision.management.board.dto.response.BoardModelResponse;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.management.board.service.metadata.BoardModelMetadataService;
import com.example.serverprovision.provisioning.biossetting.dto.response.BiosMaterialsResponse;
import com.example.serverprovision.provisioning.biossetting.service.BiosMaterialQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BIOS 펌웨어 목록 셋째 칸의 '승인 상태' 필드와 BIOS 자료 필드, 등급에 따른 비활성의 렌더. 서비스는 대역이고
 * 컨트롤러와 템플릿, 조각은 실제로 지난다. 사유 문장이 서버의 403, 409 본문과 같은 문장임을 함께 고정한다.
 */
@WebMvcTest(controllers = BiosMetadataController.class)
class BiosFirmwareApprovalScreenFlowTest {

    private static final String LOCKED = "승인된 펌웨어는 승인을 취소한 뒤에 바꿀 수 있습니다.";
    private static final String EDIT_DENIED = "BIOS 펌웨어는 관리자만 등록하거나 바꿀 수 있습니다.";
    private static final String MATERIAL_DENIED = "BIOS 자료는 관리자만 올리거나 지울 수 있습니다.";
    private static final String APPROVAL_DENIED = "승인은 최고 관리자만 할 수 있습니다.";
    private static final String COVERAGE = "메뉴 XML 에 놓인 속성 4100개, 속성 JSON 에만 있는 속성 221개";

    @Autowired MockMvc mvc;
    @MockitoBean BiosService biosService;
    @MockitoBean BoardModelMetadataService boardModelService;
    @MockitoBean BiosFirmwareFilePolicy biosFirmwareFilePolicy;
    @MockitoBean BiosFirmwareApprovalQueryService approvalQueryService;
    @MockitoBean BiosMaterialQueryService materialQueryService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private static BiosResponse bios(long id, String version, boolean deleted) {
        return bios(id, version, deleted, false);
    }

    /** @param usable 굽기 목표가 될 수 있는 펌웨어인가(서비스가 {@code BoardBIOS.isUsable()} 로 채운다) */
    private static BiosResponse bios(long id, String version, boolean deleted, boolean usable) {
        return new BiosResponse(id, 10L, "BIOS " + version, version, "/fw/" + version, "f.nsh", "h", 1, 1L, null,
                IntegrityStatus.NOT_VERIFIED, true, deleted, false, false, false, false, usable, null);
    }

    private void board(Long latestId, BiosResponse... rows) {
        given(biosService.findAllGrouped(any())).willReturn(List.of(new BoardWithBiosListResponse(
                10L, Vendor.GIGABYTE, "Gigabyte", "MS04-CE0", false, latestId, Arrays.asList(rows))));
    }

    private static BiosMaterialsResponse.Cell cell(String kindPath, String badge, String source, String count, boolean deletable) {
        return new BiosMaterialsResponse.Cell(kindPath, badge, source, false, count, deletable);
    }

    /** 미검증 F32(올린 자료 두 가지)와 승인된 F31(넘긴 자료 두 가지, 잠김). */
    private void unverifiedAndApproved(String f32ActionBlock, String f32UploadBlock, boolean f32Deletable) {
        board(8L, bios(7L, "F32", false, false), bios(8L, "F31", false, true));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosFirmwareApprovalResponse("미검증", false, null, null, f32ActionBlock),
                8L, new BiosFirmwareApprovalResponse("승인", true, "2026-11-30 14:00", "root",
                        f32ActionBlock == null ? null : APPROVAL_DENIED)));
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosMaterialsResponse(7L,
                        cell("registry", "2026-11-30 업로드", "ops", "속성 4321개", f32Deletable),
                        cell("setup-data", "2026-11-30 업로드", "ops", "페이지 798개", f32Deletable),
                        f32UploadBlock, COVERAGE),
                8L, new BiosMaterialsResponse(8L,
                        cell("registry", "배포 이관", null, "속성 4321개", false),
                        cell("setup-data", "배포 이관", null, "페이지 798개", false),
                        f32UploadBlock == null ? LOCKED : f32UploadBlock, COVERAGE)));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("최고 관리자: 미검증 펌웨어에는 [승인], 승인된 펌웨어에는 [승인 취소] 와 바꾼 사람, 때가 보인다. 둘째 칸의 미검증 표지는 미검증 펌웨어에만 붙는다")
    void superAdmin_approvalField() throws Exception {
        unverifiedAndApproved(null, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>승인 상태</dt>")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/approval/approve\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline-success\">승인</button>")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/8/approval/revoke\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline\">승인 취소</button>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-green\">승인</span>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">미검증</span>")))
                .andExpect(content().string(containsString("<div class=\"n-note\">2026-11-30 14:00 root</div>")))
                .andExpect(content().string(containsString("<span class=\"n-note\">미검증</span>")))
                .andExpect(content().string(not(containsString(APPROVAL_DENIED))))
                .andExpect(content().string(not(containsString(EDIT_DENIED))));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("순위 1 위인 미검증 펌웨어는 최신 후보가 아니다. 순위를 바꾼 화면이 '최신' 표시를 옮길 자리는 서버가 항목마다 그려 준다")
    void latestCandidateMark_followsServerPredicate() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesPattern("(?s).*data-os-id=\"7\"\\s+data-latest-candidate=\"false\".*")))
                .andExpect(content().string(matchesPattern("(?s).*data-os-id=\"8\"\\s+data-latest-candidate=\"true\".*")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("BIOS 자료 필드: 출처와 올린 사람, 항목 수, 대조 한 줄이 보인다. 미검증 펌웨어의 자료만 지울 수 있고 승인된 펌웨어는 잠금 사유로 막힌다")
    void materialsFields() throws Exception {
        unverifiedAndApproved(null, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<dt>속성 JSON</dt>")))
                .andExpect(content().string(containsString("<dt>메뉴 XML</dt>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">2026-11-30 업로드</span>")))
                .andExpect(content().string(containsString("<span>속성 4321개</span>")))
                .andExpect(content().string(containsString("<span>페이지 798개</span>")))
                .andExpect(content().string(containsString("<span class=\"n-note\">ops</span>")))
                .andExpect(content().string(containsString("<span class=\"n-badge n-badge-gray\">배포 이관</span>")))
                .andExpect(content().string(containsString("<dt>자료 대조</dt>")))
                .andExpect(content().string(containsString("<dd>" + COVERAGE + "</dd>")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/registry/delete\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/materials/setup-data/delete\"")))
                .andExpect(content().string(containsString("data-confirm-material-delete data-resource-label=\"BIOS F32 메뉴 XML\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-danger\">삭제</button>")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/8/materials/registry/delete"))))
                .andExpect(content().string(containsString("<a href=\"/management/bios/10/bios/7/materials/new\"")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/8/materials/new"))))
                .andExpect(content().string(containsString("data-tooltip=\"" + LOCKED + "\"")))
                .andExpect(content().string(containsString("<button type=\"button\" class=\"n-btn n-btn-secondary\" disabled>자료 올리기</button>")))
                .andExpect(content().string(containsString("id=\"confirmMaterialDeleteModal\"")))
                .andExpect(content().string(containsString("/management/bios/bios-material-delete.js")));
    }

    @Test
    @WithMockUser(roles = {"ADMIN", "USER"})
    @DisplayName("관리자 등급: 승인 버튼은 비활성이고 사유가 보인다. 승인 요청 폼은 그리지 않는다. 등록과 수정, 순위는 열려 있다")
    void admin_approvalBlocked() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, null, true);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-tooltip=\"" + APPROVAL_DENIED + "\"")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline-success\" disabled>승인</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-outline\" disabled>승인 취소</button>")))
                .andExpect(content().string(not(containsString("/approval/approve"))))
                .andExpect(content().string(not(containsString("/approval/revoke"))))
                .andExpect(content().string(containsString("data-rank-enabled=\"true\"")))
                .andExpect(content().string(containsString("href=\"/management/bios/new\"")))
                .andExpect(content().string(containsString("href=\"/management/bios/10/bios/7/edit\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/7/toggle\"")));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급: 등록, 수정, 삭제, 순위, 상태 전환이 비활성이고 그 사유는 화면 위 안내 띠가 한 번만 말한다. 사유가 다른 자료 올리기는 버튼 곁에 둔다. 링크와 폼은 그리지 않고 무결성 검증만 남는다")
    void user_everythingBlocked() throws Exception {
        unverifiedAndApproved(APPROVAL_DENIED, MATERIAL_DENIED, false);

        mvc.perform(get("/management/bios"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<div class=\"n-alert n-alert-info\" role=\"status\">" + EDIT_DENIED + "</div>")))
                .andExpect(content().string(not(containsString("data-tooltip=\"" + EDIT_DENIED + "\""))))
                .andExpect(content().string(containsString("<button type=\"button\" class=\"n-btn n-btn-primary\" disabled>+ BIOS 등록</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-sm n-btn-secondary n-btn-block\" disabled>+ BIOS 등록</button>")))
                .andExpect(content().string(containsString("data-rank-enabled=\"false\"")))
                .andExpect(content().string(containsString("n-rank-handle n-rank-handle-disabled")))
                .andExpect(content().string(containsString("aria-label=\"" + EDIT_DENIED + "\"")))
                .andExpect(content().string(not(containsString("id=\"fwRankHint\""))))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-secondary\" disabled>수정</button>")))
                .andExpect(content().string(containsString("class=\"n-btn n-btn-outline-danger\" disabled>삭제</button>")))
                .andExpect(content().string(containsString("disabled>비활성화</button>")))
                .andExpect(content().string(containsString("disabled>사용 중단 권고</button>")))
                .andExpect(content().string(containsString("data-tooltip=\"" + MATERIAL_DENIED + "\"")))
                .andExpect(content().string(not(containsString("href=\"/management/bios/new\""))))
                .andExpect(content().string(not(containsString("/management/bios/10/new"))))
                .andExpect(content().string(not(containsString("/bios/7/edit"))))
                .andExpect(content().string(not(containsString("action=\"/management/bios/10/bios/7/delete\""))))
                .andExpect(content().string(not(containsString("action=\"/management/bios/10/bios/7/toggle\""))))
                .andExpect(content().string(not(containsString("/materials/new"))))
                .andExpect(content().string(not(containsString("/materials/registry/delete"))))
                .andExpect(content().string(containsString("data-verify-url=\"/management/bios/10/bios/7/verify\"")));
    }

    @Test
    @WithMockUser(roles = {"SUPER_ADMIN", "ADMIN", "USER"})
    @DisplayName("휴지통 펌웨어: 승인 상태는 보이고 자료 필드와 [자료 올리기] 는 그리지 않는다. 자료가 한 가지도 없으면 '미등록' 으로 쓴다")
    void trashedAndEmpty() throws Exception {
        board(null, bios(9L, "F29", true), bios(7L, "F32", false));
        given(approvalQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                9L, new BiosFirmwareApprovalResponse("승인", true, "2026-11-29 09:00", "root", null),
                7L, new BiosFirmwareApprovalResponse("미검증", false, null, null,
                        "속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.")));
        given(materialQueryService.forFirmwares(any(), any())).willReturn(Map.of(
                7L, new BiosMaterialsResponse(7L, null, null, null, null)));

        mvc.perform(get("/management/bios?includeDeleted=true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/9/approval/revoke\"")))
                .andExpect(content().string(not(containsString("/management/bios/10/bios/9/materials"))))
                .andExpect(content().string(containsString("미등록")))
                .andExpect(content().string(not(containsString("<dt>자료 대조</dt>"))))
                .andExpect(content().string(containsString("data-tooltip=\"속성 JSON 과 메뉴 XML 이 모두 있어야 승인할 수 있습니다.\"")))
                .andExpect(content().string(containsString("action=\"/management/bios/10/bios/9/restore\"")))
                .andExpect(content().string(not(containsString("data-latest-mark"))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("수정 화면: 승인된 펌웨어는 버전 칸이 읽기 전용이고 사유가 보인다. 미검증 펌웨어는 종전 안내가 보인다")
    void editForm_versionLock() throws Exception {
        given(boardModelService.findById(10L)).willReturn(new BoardModelResponse(
                10L, Vendor.GIGABYTE, "MS04-CE0", "", true, false, false, LifecycleStage.ACTIVE, null));
        given(biosService.findBios(10L, 8L)).willReturn(bios(8L, "F31", false));
        given(biosService.findBios(10L, 7L)).willReturn(bios(7L, "F32", false));
        given(approvalQueryService.versionLockReason(10L, 8L)).willReturn(Optional.of(LOCKED));
        given(approvalQueryService.versionLockReason(10L, 7L)).willReturn(Optional.empty());

        mvc.perform(get("/management/bios/10/bios/8/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("readonly=\"readonly\"")))
                .andExpect(content().string(containsString("<div class=\"n-hint\">" + LOCKED + "</div>")))
                .andExpect(content().string(not(containsString("같은 메인보드 안에서 버전은 유일해야 합니다."))));

        mvc.perform(get("/management/bios/10/bios/7/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("같은 메인보드 안에서 버전은 유일해야 합니다.")))
                .andExpect(content().string(not(containsString(LOCKED))));
    }
}
