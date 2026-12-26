package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

import java.util.Optional;

/**
 * 펌웨어 업데이트 단계 요청 ({@code "type": "BASIC_UPDATE"}).
 *
 * <p>보드는 하나 이상 지정하고(자동 감지는 U10 전 데이터만), BIOS · BMC 는 최신 버전({@code LATEST}) 또는 직접 지정을
 * 고른다. 계약은 의도만 운반하며, 최신 해석은 execution 도메인이 수행한다.</p>
 */
@Getter
public class BasicUpdateRequest extends AbstractProcessRequest {

    public static final String FIRMWARE_NEEDS_SINGLE_BOARD = "메인보드를 하나만 고르면 버전을 지정할 수 있습니다.";

    @NotNull(message = "보드 모델 선택은 필수 값입니다.")
    @Valid
    private final BoardModelSelectionRequest boardModel;

    @NotNull(message = "BIOS 선택은 필수 값입니다.")
    @Valid
    private final FirmwareSelectionRequest bios;

    @NotNull(message = "BMC 선택은 필수 값입니다.")
    @Valid
    private final FirmwareSelectionRequest bmc;

    @JsonCreator
    public BasicUpdateRequest(
            @JsonProperty("boardModel") BoardModelSelectionRequest boardModel,
            @JsonProperty("bios")       FirmwareSelectionRequest bios,
            @JsonProperty("bmc")        FirmwareSelectionRequest bmc
    ) {
        this.boardModel = boardModel;
        this.bios       = bios;
        this.bmc        = bmc;
    }

    /**
     * 보드가 하나로 정해지지 않으면(둘 이상 또는 옛 자동 감지) BIOS · BMC 는 최신 버전만 허용한다. 펌웨어는 보드별 바이너리라
     * 버전 하나를 여러 보드에 지정할 수 없다(U10 Q4). UI 는 같은 규칙으로 펌웨어 select 를 잠그고, 여기는 direct POST 안전망이다.
     */
    @AssertTrue(message = FIRMWARE_NEEDS_SINGLE_BOARD)
    public boolean isFirmwareSelectionCoherent() {
        if (boardModel == null || bios == null || bmc == null) return true;  // @NotNull 위반이 이미 보고된다.
        if (boardModel.isSingleBoard()) return true;
        return bios.isLatest() && bmc.isLatest();
    }

    /** 보드 하나에 BIOS 버전을 지정했으면 그 펌웨어 id. 이때만 굽기 목표가 정의서에 고정된다(U12 템플릿 지정 차단의 기준). */
    @JsonIgnore
    public Optional<Long> pinnedBiosFirmwareId() {
        if (boardModel == null || bios == null || !boardModel.isSingleBoard() || bios.isLatest()) {
            return Optional.empty();
        }
        return Optional.ofNullable(bios.firmwareId());
    }

    /** BIOS 와 BMC 가운데 하나라도 최신을 고르는가. 그러면 굽는 펌웨어가 이 요청에 적혀 있지 않다. */
    public boolean picksLatest() {
        return bios.isLatest() || bmc.isLatest();
    }

    @Override
    public SettingProcessType processType() {
        return SettingProcessType.BASIC_UPDATE;
    }

    /** 펌웨어는 보드별 바이너리라 이 단계는 보드 선택을 그대로 요구사항으로 내놓는다(U3-5-a). */
    @Override
    public BoardModelSelectionRequest requiredBoardModel() {
        return boardModel;
    }
}
