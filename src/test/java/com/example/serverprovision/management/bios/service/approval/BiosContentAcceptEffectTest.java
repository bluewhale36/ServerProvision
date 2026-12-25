package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.marker.ContentAcceptNotice;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosFirmwareInUseException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 내용 변경 수용에 따르는 BIOS 승인 취소(HF67). 승인된 펌웨어만 바뀌고, 쓰이는 중이면 승인 여부와 무관하게 막는다. */
class BiosContentAcceptEffectTest {

    private static final LocalDateTime APPROVED_AT = LocalDateTime.of(2026, 11, 30, 10, 0);
    private static final LocalDateTime ACCEPTED_AT = LocalDateTime.of(2026, 12, 24, 14, 0);

    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosFirmwareUseProbe useProbe = mock(BiosFirmwareUseProbe.class);
    private final BiosApprovalConfirmQueryService approvalConfirmQueryService = mock(BiosApprovalConfirmQueryService.class);
    private final BiosMaterialPresence materials = mock(BiosMaterialPresence.class);
    private final BiosContentAcceptEffect effect = new BiosContentAcceptEffect(biosRepository,
            new BiosFirmwareApprovalPolicy(materials, useProbe), approvalConfirmQueryService, materials);

    private BoardBIOS firmware(long id, boolean approved) {
        BoardBIOS bios = BoardBIOS.builder()
                .id(id).boardModel(BoardModel.builder().id(5L).vendor(Vendor.GIGABYTE).modelName("MS04-CE0")
                        .isEnabled(true).isDeleted(false).build())
                .name("bios" + id).version("F29").treeRootPath("/fw/f29").entrypointRelativePath("f.nsh")
                .manifestHash("h").markerSignature("s").fileCount(1).totalBytes(10L)
                .versionRank(1).isEnabled(true).isDeleted(false).build();
        if (approved) {
            bios.approve("root", APPROVED_AT);
        }
        given(biosRepository.findById(id)).willReturn(Optional.of(bios));
        given(useProbe.inUseReason(id)).willReturn(Optional.empty());
        return bios;
    }

    @Test
    @DisplayName("BIOS 펌웨어에만 끼운다")
    void supportsBiosOnly() {
        assertThat(effect.supportedType()).isEqualTo(ResourceType.BIOS_BUNDLE);
    }

    @Test
    @DisplayName("승인된 펌웨어: 안내 문장을 내고, 수용하면 미검증으로 바뀌며 수용한 계정과 시각이 남는다")
    void revokesApprovedFirmware() {
        BoardBIOS bios = firmware(8L, true);

        assertThat(effect.noticeOf(8L)).contains(new ContentAcceptNotice(BiosContentAcceptEffect.NOTICE, List.of()));
        assertThat(effect.blockOf(8L)).isEmpty();
        effect.onAccepted(8L, "root2", ACCEPTED_AT);

        assertThat(bios.isApproved()).isFalse();
        assertThat(bios.getApproval().getChangedBy()).isEqualTo("root2");
        assertThat(bios.getApproval().getChangedAt()).isEqualTo(ACCEPTED_AT);
    }

    @Test
    @DisplayName("승인된 펌웨어의 안내: 승인이 취소된다는 문장과, 승인 취소 창과 같은 영향 문장을 그 순서로 낸다")
    void noticesCarryRevokeWarnings() {
        BoardBIOS bios = firmware(8L, true);
        String running = "이 펌웨어를 지정한 할당으로 프로비저닝 중인 서버가 있습니다.";
        String target = "'최신 버전' 을 고른 세팅 정의서가 굽는 BIOS 펌웨어가 이 펌웨어에서 F28 버전으로 바뀝니다.";
        given(approvalConfirmQueryService.revokeWarnings(bios)).willReturn(List.of(target, running));

        assertThat(effect.noticeOf(8L))
                .contains(new ContentAcceptNotice(BiosContentAcceptEffect.NOTICE, List.of(target, running)));
    }

    @Test
    @DisplayName("자료를 다 갖춘 미검증 펌웨어: 수용하면 그 자료로 승인하지 못한다는 안내를 낸다. 영향 문장은 없다")
    void noticesStaleMaterialsForUnapprovedFirmware() {
        firmware(7L, false);
        given(materials.hasBoth(7L)).willReturn(true);

        assertThat(effect.noticeOf(7L)).contains(new ContentAcceptNotice(
                "수용하면 지금 있는 BIOS 자료로는 승인할 수 없습니다. 승인하려면 BIOS 자료를 다시 받아야 합니다.", List.of()));
    }

    @Test
    @DisplayName("자료가 모자란 미검증 펌웨어와 없는 펌웨어: 안내가 없고 아무것도 바꾸지 않는다")
    void leavesUnapprovedFirmware() {
        BoardBIOS bios = firmware(7L, false);
        given(biosRepository.findById(404L)).willReturn(Optional.empty());

        assertThat(effect.noticeOf(7L)).isEmpty();
        assertThat(effect.noticeOf(404L)).isEmpty();
        assertThat(effect.blockOf(7L)).isEmpty();
        assertThat(effect.blockOf(404L)).isEmpty();
        assertThatCode(() -> effect.onAccepted(7L, "root", ACCEPTED_AT)).doesNotThrowAnyException();
        assertThatCode(() -> effect.onAccepted(404L, "root", ACCEPTED_AT)).doesNotThrowAnyException();
        assertThat(bios.isApproved()).isFalse();
    }

    @Test
    @DisplayName("다른 작업이 쓰는 승인된 펌웨어: 승인 취소와 같은 사유로 막고 승인은 그대로다")
    void rejectsFirmwareInUse() {
        BoardBIOS bios = firmware(8L, true);
        given(useProbe.inUseReason(8L)).willReturn(Optional.of("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다."));

        assertThat(effect.blockOf(8L)).contains("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다.");
        assertThatThrownBy(() -> effect.onAccepted(8L, "root", ACCEPTED_AT))
                .isInstanceOf(BiosFirmwareInUseException.class)
                .hasMessage("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다.");
        assertThat(bios.isApproved()).isTrue();
    }

    @Test
    @DisplayName("자료 수집이 쓰는 승인되지 않은 펌웨어: 되돌릴 승인이 없어도 수용을 막는다. 수집이 끝나야 받은 자료가 수용보다 앞선 것으로 남는다")
    void rejectsUnapprovedFirmwareInUse() {
        BoardBIOS bios = firmware(7L, false);
        given(useProbe.inUseReason(7L)).willReturn(Optional.of("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다."));

        assertThat(effect.blockOf(7L)).contains("BIOS 자료 수집이 이 펌웨어를 쓰고 있습니다.");
        assertThatThrownBy(() -> effect.onAccepted(7L, "root", ACCEPTED_AT))
                .isInstanceOf(BiosFirmwareInUseException.class);
        assertThat(bios.isApproved()).isFalse();
    }
}
