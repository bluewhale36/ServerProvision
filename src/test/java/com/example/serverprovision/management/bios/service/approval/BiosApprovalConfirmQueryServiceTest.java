package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.dto.response.BiosApprovalTemplateImpactResponse;
import com.example.serverprovision.management.bios.dto.request.BiosApprovalTemplatePickerRequest;
import com.example.serverprovision.management.bios.dto.response.BiosApproveConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeConfirmResponse;
import com.example.serverprovision.management.bios.dto.response.BiosRevokeDependentsResponse;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.enums.BiosApprovalTemplateRelation;
import com.example.serverprovision.management.bios.enums.BiosFirmwareDesignatedUse;
import com.example.serverprovision.management.bios.exception.BiosAccessDeniedException;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosApprovalImpactProvider;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * [승인] 과 [승인 취소] 의 확인 창이 보일 내용. 굽기 목표가 바뀌는지의 판정과 문장, 창을 여는 사이 막힌 경우를 고정한다.
 * 템플릿과 정의서의 사정은 창구의 대역이 답한다.
 */
class BiosApprovalConfirmQueryServiceTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);
    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final BiosRevokeDependentsResponse NO_DEPENDENTS =
            new BiosRevokeDependentsResponse(0, 0, 0, 0, BiosFirmwareDesignatedUse.NONE);

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosMaterialPresence materials = mock(BiosMaterialPresence.class);
    private final BiosFirmwareUseProbe firmwareUseProbe = mock(BiosFirmwareUseProbe.class);
    private final BiosApprovalImpactProvider impactProvider = mock(BiosApprovalImpactProvider.class);
    private final BiosApprovalConfirmQueryService service = new BiosApprovalConfirmQueryService(biosRepository,
            new BiosFirmwareApprovalPolicy(materials, firmwareUseProbe), impactProvider);

    private final BoardModel board = board(5L, "MS73-HB1");
    private final BoardBIOS f47 = firmware(1L, board, "F47");
    private final BoardBIOS f46 = approvedFirmware(2L, board, "F46");
    private final BoardBIOS f44 = approvedFirmware(3L, board, "F44");

    @BeforeEach
    void setUp() {
        given(materials.hasBoth(any())).willReturn(true);
        given(firmwareUseProbe.inUseReason(any())).willReturn(Optional.empty());
        given(impactProvider.templatesFor(any())).willReturn(BiosApprovalTemplateImpactResponse.none());
        given(impactProvider.dependentsOf(any(), any())).willReturn(NO_DEPENDENTS);
        ranked(f47, f46, f44);
    }

    private void ranked(BoardBIOS... rankOrdered) {
        given(biosRepository.findAllByBoardModel_IdAndIsDeletedFalseOrderByVersionRankAsc(5L)).willReturn(List.of(rankOrdered));
        for (BoardBIOS bios : rankOrdered) {
            given(biosRepository.findByIdAndBoardModel_Id(bios.getId(), 5L)).willReturn(Optional.of(bios));
        }
    }

    @Test
    @DisplayName("승인 창: 승인하면 굽기 목표가 이 펌웨어로 바뀌는 경우. 지금 목표의 버전과 막히는 조건을 주의로 말한다")
    void approve_targetShifts() {
        BiosApproveConfirmResponse confirm = service.approveConfirm(5L, 1L, BiosApprovalTemplatePickerRequest.none(), SUPER);

        assertThat(confirm.blocked()).isFalse();
        assertThat(confirm.boardName()).isEqualTo("MS73-HB1");
        assertThat(confirm.version()).isEqualTo("F47");
        assertThat(confirm.targetNotice()).isNull();
        assertThat(confirm.targetWarning())
                .startsWith("승인하면 '최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 F46 버전에서 이 펌웨어로 바뀝니다.")
                .contains("'최신 버전' 과 'BIOS 설정' 을 함께 쓰는 세팅 정의서는, 이 펌웨어를 기준이나 호환으로 두지 않은 템플릿을 고르면 할당과 개시가 막힙니다.")
                .endsWith("진행 중인 서버는 BIOS 를 굽기 전이면 대기하고, 풀리지 않으면 실패합니다.");
        verify(impactProvider).templatesFor(f47);
    }

    @Test
    @DisplayName("승인 창: 지금 굽기 목표가 없는 메인보드에서는 이 펌웨어가 목표가 된다고 말한다")
    void approve_targetAppears() {
        BoardBIOS other = firmware(4L, board, "F45");
        ranked(f47, other);

        assertThat(service.approveConfirm(5L, 1L, BiosApprovalTemplatePickerRequest.none(), SUPER).targetWarning())
                .startsWith("승인하면 '최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어가 됩니다.");
    }

    @Test
    @DisplayName("승인 창: 앞 순위에 굽을 수 있는 펌웨어가 있으면 굽기 목표가 바뀌지 않는다고 알리고 템플릿 줄은 그대로 묻는다")
    void approve_targetUnchanged() {
        BoardBIOS older = firmware(9L, board, "F43");
        ranked(f46, f44, older);

        BiosApproveConfirmResponse confirm = service.approveConfirm(5L, 9L, BiosApprovalTemplatePickerRequest.none(), SUPER);

        assertThat(confirm.targetWarning()).isNull();
        assertThat(confirm.targetNotice()).isEqualTo("승인해도 굽기 목표는 바뀌지 않습니다. 지금 굽기 목표는 F46 버전입니다.");
        verify(impactProvider).templatesFor(older);
    }

    @Test
    @DisplayName("승인 창: 조회 조건은 표에 보일 줄만 추린다. 템플릿 전부는 그대로 실려 창의 문장을 정한다")
    void approve_conditionNarrowsRowsOnly() {
        BiosApprovalTemplateImpactResponse all = new BiosApprovalTemplateImpactResponse(true, List.of(
                new BiosApprovalTemplateImpactResponse.Row(12L, "표준", BiosApprovalTemplateRelation.ADDABLE, 0, 3, List.of(), "/copy/12"),
                new BiosApprovalTemplateImpactResponse.Row(13L, "성능", BiosApprovalTemplateRelation.MISMATCHED, 2, 1, List.of(), "/copy/13")));
        given(impactProvider.templatesFor(f47)).willReturn(all);

        BiosApproveConfirmResponse narrowed = service.approveConfirm(5L, 1L,
                new BiosApprovalTemplatePickerRequest("성능", Set.of(BiosApprovalTemplateRelation.MISMATCHED)), SUPER);

        assertThat(narrowed.shownRows()).extracting(BiosApprovalTemplateImpactResponse.Row::templateId).containsExactly(13L);
        assertThat(narrowed.templates()).isSameAs(all);
        assertThat(narrowed.templates().hasAddable()).isTrue();
        assertThat(service.approveConfirm(5L, 1L, BiosApprovalTemplatePickerRequest.none(), SUPER).shownRows()).hasSize(2);
    }

    @Test
    @DisplayName("승인 창: 창을 여는 사이 막혔으면 사유만 담고 영향을 묻지 않는다. 사유는 버튼과 서버 가드의 문장이다")
    void approve_blocked() {
        assertThat(service.approveConfirm(5L, 2L, BiosApprovalTemplatePickerRequest.none(), SUPER).blockReason()).isEqualTo("이미 승인된 펌웨어입니다.");

        given(firmwareUseProbe.inUseReason(1L)).willReturn(Optional.of("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다."));
        BiosApproveConfirmResponse inUse = service.approveConfirm(5L, 1L, BiosApprovalTemplatePickerRequest.none(), SUPER);
        assertThat(inUse.blocked()).isTrue();
        assertThat(inUse.blockReason()).isEqualTo("이 펌웨어로 BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        assertThat(inUse.templates().rows()).isEmpty();
        verifyNoInteractions(impactProvider);
    }

    @Test
    @DisplayName("404 와 403: 없는 펌웨어는 404, 최고 관리자가 아니면 403 이다. 영향을 묻지 않는다")
    void notFoundAndForbidden() {
        given(biosRepository.findByIdAndBoardModel_Id(99L, 5L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.approveConfirm(5L, 99L, BiosApprovalTemplatePickerRequest.none(), SUPER)).isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.revokeConfirm(5L, 99L, ADMIN)).isInstanceOf(BiosNotFoundException.class);
        assertThatThrownBy(() -> service.approveConfirm(5L, 1L, BiosApprovalTemplatePickerRequest.none(), ADMIN))
                .isInstanceOf(BiosAccessDeniedException.class).hasMessage("승인은 최고 관리자만 할 수 있습니다.");
        assertThatThrownBy(() -> service.revokeConfirm(5L, 2L, ADMIN)).isInstanceOf(BiosAccessDeniedException.class);
        verifyNoInteractions(impactProvider);
    }

    @Test
    @DisplayName("승인 취소 창: 굽기 목표가 다음 펌웨어로 내려가는 경우. 표의 순서대로 해당하는 문장만 든다")
    void revoke_targetDrops() {
        ranked(f47, f46, f44);
        given(impactProvider.dependentsOf(eq(f46), eq(Optional.of(f44))))
                .willReturn(new BiosRevokeDependentsResponse(1, 4, 2, 3, BiosFirmwareDesignatedUse.RUNNING));

        BiosRevokeConfirmResponse confirm = service.revokeConfirm(5L, 2L, SUPER);

        assertThat(confirm.blocked()).isFalse();
        assertThat(confirm.warnings()).containsExactly(
                "'최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어에서 F44 버전으로 바뀝니다.",
                "이 펌웨어는 기준이나 호환으로 두었지만 F44 버전은 두지 않은 BIOS 세팅 템플릿이 2개 있습니다(그 템플릿을 쓰는 세팅 정의서 3개)."
                        + " '최신 버전' 과 'BIOS 설정' 을 함께 쓰는 세팅 정의서가 그 템플릿을 고르면 할당과 개시가 새로 막히고, 진행 중인 서버는 대기하거나 실패합니다.",
                "이 펌웨어가 기준인 BIOS 세팅 템플릿 1개는 수정할 수 없게 됩니다.",
                "이 펌웨어를 호환 펌웨어로 둔 BIOS 세팅 템플릿이 4개 있습니다. 그 템플릿의 호환 펌웨어 목록에는 남고, 다시 승인할 때까지 쓰이지 않습니다.",
                BiosFirmwareDesignatedUse.RUNNING.revokeWarning().orElseThrow());
    }

    @Test
    @DisplayName("승인이 풀릴 때의 영향 문장: 내용 변경 수용 창이 받는 것이 승인 취소 창의 문장과 같다")
    void revokeWarnings_sameAsRevokeConfirm() {
        ranked(f47, f46, f44);
        given(impactProvider.dependentsOf(eq(f46), eq(Optional.of(f44))))
                .willReturn(new BiosRevokeDependentsResponse(0, 0, 0, 0, BiosFirmwareDesignatedUse.RUNNING));

        assertThat(service.revokeWarnings(f46))
                .isEqualTo(service.revokeConfirm(5L, 2L, SUPER).warnings())
                .containsExactly(
                        "'최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어에서 F44 버전으로 바뀝니다.",
                        BiosFirmwareDesignatedUse.RUNNING.revokeWarning().orElseThrow());
    }

    @Test
    @DisplayName("승인 취소 창: 굽을 수 있는 펌웨어가 없어지는 경우. 다음 목표를 창구에 넘기지 않는다")
    void revoke_targetVanishes() {
        BoardBIOS disabled = BoardBIOS.builder().id(8L).boardModel(board).name("BIOS F40").version("F40")
                .versionRank(8).isEnabled(false).isDeleted(false).build();
        disabled.approve("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);
        ranked(f47, f46, disabled);

        BiosRevokeConfirmResponse confirm = service.revokeConfirm(5L, 2L, SUPER);

        assertThat(confirm.warnings()).containsExactly(
                "굽을 수 있는 BIOS 펌웨어(승인되고 활성인 펌웨어)가 없어집니다. '최신 버전' 을 고른 세팅 정의서는 BIOS 를 굽지 않습니다."
                        + " 'BIOS 설정' 단계가 있으면 개시가 막히고, 진행 중인 서버는 대기하거나 실패합니다.");
        verify(impactProvider).dependentsOf(f46, Optional.empty());
    }

    @Test
    @DisplayName("승인 취소 창: 굽기 목표가 아닌 펌웨어는 목표의 문장이 없다. 기대는 것이 없으면 문장이 하나도 없다")
    void revoke_notTarget() {
        ranked(f47, f46, f44);
        given(impactProvider.dependentsOf(eq(f44), eq(Optional.empty())))
                .willReturn(new BiosRevokeDependentsResponse(0, 1, 0, 0, BiosFirmwareDesignatedUse.DEFINED));

        assertThat(service.revokeConfirm(5L, 3L, SUPER).warnings()).containsExactly(
                "이 펌웨어를 호환 펌웨어로 둔 BIOS 세팅 템플릿이 1개 있습니다. 그 템플릿의 호환 펌웨어 목록에는 남고, 다시 승인할 때까지 쓰이지 않습니다.",
                BiosFirmwareDesignatedUse.DEFINED.revokeWarning().orElseThrow());

        given(impactProvider.dependentsOf(eq(f44), eq(Optional.empty()))).willReturn(NO_DEPENDENTS);
        assertThat(service.revokeConfirm(5L, 3L, SUPER).warnings()).isEmpty();
    }

    @Test
    @DisplayName("승인 취소 창: 미검증 펌웨어와 수집 중인 펌웨어는 사유만 담는다")
    void revoke_blocked() {
        assertThat(service.revokeConfirm(5L, 1L, SUPER).blockReason()).isEqualTo("승인된 펌웨어만 승인을 취소할 수 있습니다.");
        verifyNoInteractions(impactProvider);
    }
}
