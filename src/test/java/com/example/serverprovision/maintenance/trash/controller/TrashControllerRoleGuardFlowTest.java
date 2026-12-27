package com.example.serverprovision.maintenance.trash.controller;

import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.TrashActionGuards;
import com.example.serverprovision.global.trash.TrashPolicy;
import com.example.serverprovision.global.trash.service.PurgeExecutor;
import com.example.serverprovision.global.trash.service.TypedNameVerifier;
import com.example.serverprovision.global.trash.service.UserPurgeService;
import com.example.serverprovision.maintenance.reconciliation.service.PathReconciliationService;
import com.example.serverprovision.maintenance.trash.service.TrashTtlExtensionService;
import com.example.serverprovision.management.bios.config.BiosTrashActionGuard;
import com.example.serverprovision.management.board.config.BoardTrashActionGuard;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 휴지통 화면의 등급 가드. BIOS 펌웨어와 메인보드의 복구, 연장, 영구 삭제, 정리는 관리자 이상이고,
 * 가드를 끼우지 않은 자원 종류는 종전대로 누구나 한다. 가드는 실제 빈으로 돌려 행의 사유와 403 본문이 같은지 본다.
 */
@Import({TrashActionGuards.class, BiosTrashActionGuard.class, BoardTrashActionGuard.class})
@WebMvcTest(controllers = TrashController.class)
class TrashControllerRoleGuardFlowTest {

    private static final String BOARD_DENIED = "휴지통의 메인보드는 관리자만 처리할 수 있습니다.";
    private static final String BIOS_DENIED = "휴지통의 BIOS 펌웨어는 관리자만 처리할 수 있습니다.";

    @Autowired MockMvc mvc;
    @MockitoBean UserPurgeService userPurgeService;
    @MockitoBean TrashTtlExtensionService trashTtlExtensionService;
    @MockitoBean MarkableScanner markableScanner;
    @MockitoBean TrashPolicy trashPolicy;
    @MockitoBean PurgeExecutor purgeExecutor;
    @MockitoBean TypedNameVerifier typedNameVerifier;
    @MockitoBean PathReconciliationService pathReconciliationService;
    @MockitoBean JpaMetamodelMappingContext jpaMetamodelMappingContext;

    private void givenTrashedBoard() {
        BoardModel board = BoardModel.builder().id(7L).vendor(Vendor.GIGABYTE).modelName("MS74-HB0")
                .isEnabled(true).isDeprecated(false).isDeleted(false).build();
        board.softDelete();
        board.markTrashed(null);
        given(trashPolicy.getTtl()).willReturn(Duration.ofDays(30));
        given(trashPolicy.getTtlDays()).willReturn(30);
        given(pathReconciliationService.openDriftIdsOf(any())).willReturn(Map.of());
        given(markableScanner.supportedType()).willReturn(ResourceType.BOARD_MODEL);
        given(markableScanner.findTrashed()).willReturn(List.<Markable>of(board));
        given(markableScanner.findGhostMarkables()).willReturn(List.of());
        given(markableScanner.findDeletedChildLabels(7L)).willReturn(List.of());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("사용자 등급: 메인보드 행의 [복구], 연장, [영구 삭제] 가 비활성이고, 등급 사유가 표 위 띠와 세 버튼의 말풍선에 있다. 터치 기기의 아래 글자는 끈다")
    void user_rowBlocked() throws Exception {
        givenTrashedBoard();

        mvc.perform(get("/maintenance/trash"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<div class=\"n-alert n-alert-info\" role=\"status\">" + BOARD_DENIED + "</div>")))
                .andExpect(result -> assertThat(StringUtils.countOccurrencesOf(result.getResponse().getContentAsString(),
                        "data-tooltip=\"" + BOARD_DENIED + "\" data-tooltip-touch=\"off\"")).isEqualTo(3))
                .andExpect(content().string(containsString("disabled=\"disabled\">복구</button>")))
                .andExpect(content().string(containsString("disabled=\"disabled\">영구 삭제</button>")))
                .andExpect(content().string(not(containsString("이 자원 종류는 보존 기간을 연장할 수 없습니다."))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("관리자: 등급 사유가 없고 복구와 영구 삭제가 열려 있다. 연장은 자원 종류의 사유로만 막힌다")
    void admin_rowOpen() throws Exception {
        givenTrashedBoard();

        mvc.perform(get("/maintenance/trash"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(BOARD_DENIED))))
                .andExpect(content().string(not(containsString("disabled=\"disabled\">복구</button>"))))
                .andExpect(content().string(containsString("data-tooltip=\"이 자원 종류는 보존 기간을 연장할 수 없습니다.\"")))
                .andExpect(content().string(not(containsString("data-tooltip-touch"))));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("403: 사용자 등급이 BIOS 펌웨어와 메인보드의 복구, 연장, 영구 삭제, 정리를 직접 보내면 막히고 본문이 행의 사유와 같다")
    void user_directPostForbidden() throws Exception {
        given(markableScanner.supportedType()).willReturn(ResourceType.BIOS_BUNDLE);

        for (String action : new String[]{"restore", "extend", "clear-ghost"}) {
            mvc.perform(post("/maintenance/trash/BIOS_BUNDLE/5/" + action).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden())
                    .andExpect(content().string(containsString(BIOS_DENIED)));
        }
        mvc.perform(post("/maintenance/trash/BIOS_BUNDLE/5/purge").param("typedName", "x").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(BIOS_DENIED)));
        mvc.perform(post("/maintenance/trash/BOARD_MODEL/7/restore").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString(BOARD_DENIED)));

        verifyNoInteractions(trashTtlExtensionService, userPurgeService);
        verify(markableScanner, never()).restoreFromTrash(anyLong());
        verify(markableScanner, never()).applyGhostClear(anyLong());
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("가드가 없는 자원 종류는 사용자 등급도 된다: BMC 펌웨어의 연장은 종전대로 302 다")
    void user_unguardedTypeAllowed() throws Exception {
        mvc.perform(post("/maintenance/trash/BMC_FIRMWARE/3/extend"))
                .andExpect(status().is3xxRedirection());

        verify(trashTtlExtensionService).extend(ResourceType.BMC_FIRMWARE, 3L);
    }
}
