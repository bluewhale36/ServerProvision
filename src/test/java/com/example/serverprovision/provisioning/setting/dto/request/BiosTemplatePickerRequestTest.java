package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.BoardModelSelectionMode;
import com.example.serverprovision.provisioning.setting.enums.FirmwareSelectionMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** U12: 지정 버전이 정의서에 고정되는 조건. 조회 창 조건과 저장 요청이 같은 조건을 쓴다. */
class BiosTemplatePickerRequestTest {

    private static final FirmwareSelectionRequest LATEST = new FirmwareSelectionRequest(FirmwareSelectionMode.LATEST, null);

    private static BasicUpdateRequest update(List<Long> boards, FirmwareSelectionRequest bios) {
        return new BasicUpdateRequest(new BoardModelSelectionRequest(BoardModelSelectionMode.SPECIFIED, boards), bios, LATEST);
    }

    @Test
    @DisplayName("저장 요청: 보드 하나 + BIOS 지정일 때만 지정 펌웨어 id 가 있다")
    void pinnedBiosFirmwareId_onlyForSingleBoardSpecified() {
        FirmwareSelectionRequest f33 = new FirmwareSelectionRequest(FirmwareSelectionMode.SPECIFIED, 33L);
        assertThat(update(List.of(6L), f33).pinnedBiosFirmwareId()).hasValue(33L);
        assertThat(update(List.of(6L), LATEST).pinnedBiosFirmwareId()).isEmpty();
        assertThat(update(List.of(6L, 7L), f33).pinnedBiosFirmwareId()).isEmpty();
    }

    @Test
    @DisplayName("조회 창 조건: 보드가 하나일 때만 지정이 뜻이 있고, 칩이 비면 고른 보드 전부를 보인다")
    void pinnedAndShows() {
        assertThat(new BiosTemplatePickerRequest(List.of(6L), 33L, null, null).pinned()).hasValue(33L);
        assertThat(new BiosTemplatePickerRequest(List.of(6L, 7L), 33L, null, null).pinned()).isEmpty();

        BiosTemplatePickerRequest all = new BiosTemplatePickerRequest(List.of(6L, 7L), null, "  ", Set.of());
        assertThat(all.shows(6L)).isTrue();
        assertThat(all.shows(8L)).isFalse();
        assertThat(all.q()).isNull();

        BiosTemplatePickerRequest chip = new BiosTemplatePickerRequest(List.of(6L, 7L), null, "f33", Set.of(7L));
        assertThat(chip.shows(6L)).isFalse();
        assertThat(chip.shows(7L)).isTrue();
        assertThat(chip.matchesName("MS74 F33")).isTrue();
        assertThat(chip.matchesName("MS74 F32")).isFalse();
    }
}
