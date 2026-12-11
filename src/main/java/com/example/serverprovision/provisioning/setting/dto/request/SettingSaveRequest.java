package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Objects;

/**
 * 세팅 정의서 생성·수정 공용 요청. ({@code POST /provisioning/setting} · {@code PUT /provisioning/setting/{id}})
 *
 * <p>레거시는 {@code SettingCreateRequest} 를 PUT 에 재사용했으나 이름이 계약을 오도하므로
 * 생성·수정이 같은 스키마를 공유하는 현실을 그대로 드러내는 단일 타입으로 정정했다.
 * 스키마가 갈라지는 시점에 분리한다.</p>
 */
public record SettingSaveRequest(

        @NotBlank(message = "정의서 명칭은 필수 입력값입니다.")
        @Size(max = 128, message = "정의서 명칭은 128자 이하로 입력해야 합니다.")
        String name,

        /**
         * 프로비저닝 단계 목록. 각 항목은 {@link AbstractProcessRequest} 의 {@code "type"} 판별자로
         * 역직렬화되며, {@code @Valid} 로 concrete 타입의 제약이 재귀 적용된다.
         */
        @Valid
        @NotEmpty(message = "하나 이상의 프로비저닝 단계를 선택해야 합니다.")
        List<AbstractProcessRequest> processList
) {

    /** 저장 거절, 정의서 폼의 안내, 그런 옛 정의서의 할당 거절과 상세의 경고가 함께 쓰는 문장. */
    public static final String BIOS_SETTING_NEEDS_FIRMWARE_UPDATE = "BIOS 설정 단계는 펌웨어 업데이트 단계와 함께 있어야 합니다.";

    /**
     * OS 설치와 OS 설정이 함께 있으면 같은 OS 를 대상으로 해야 한다(사용자 확정 2026-07-05).
     * UI 는 한쪽 선택 시 다른 쪽 select 를 같은 값으로 고정(1차 차단) — 여기는 direct POST 안전망.
     * 영속 조회가 필요 없는 요청-로컬 정합이라 계열 검사기(SPI)가 아닌 Layer A 소관이다.
     */
    @AssertTrue(message = "OS 설치와 OS 설정 단계는 같은 OS 를 대상으로 해야 합니다.")
    public boolean isOsSelectionConsistent() {
        if (processList == null) {
            return true;
        }
        Long installOs = null;
        Long settingOs = null;
        for (AbstractProcessRequest process : processList) {
            if (process instanceof OSInstallationRequest install) {
                installOs = install.getOsMetadataId();
            } else if (process instanceof OSSettingRequest setting) {
                settingOs = setting.getOsMetadataId();
            }
        }
        return installOs == null || settingOs == null || installOs.equals(settingOs);
    }

    /**
     * OS 설정은 OS 설정을 지원하는 계열(지금 RHEL · Ubuntu)을 설치하는 정의서에서만 실행된다. OS 설치가 없거나 다른 계열이면 저장
     * 뒤 실행에서 반드시 멈추므로 여기서 막는다. 폼은 같은 판정({@link OSFamily#isOsSettingSupported()})으로 단계 추가와 저장을 먼저 막는다.
     */
    @AssertTrue(message = OSFamily.OS_SETTING_UNSUPPORTED)
    public boolean isOsSettingSupported() {
        if (processList == null || processList.stream().noneMatch(OSSettingRequest.class::isInstance)) {
            return true;
        }
        return processList.stream()
                .filter(OSInstallationRequest.class::isInstance)
                .map(OSInstallationRequest.class::cast)
                .findFirst()
                .map(OSInstallationRequest::osFamily)
                .filter(OSFamily::isOsSettingSupported)
                .isPresent();
    }

    /**
     * BIOS 설정 단계의 자체 보드 selector 가 SPECIFIED 면 템플릿은 1개(사용자 확정 —
     * AUTO 만 보드당 N개). 판정 기준은 자체 selector (2026-07-07 개정 — BASIC_UPDATE 와의
     * 동일성은 {@link #isBoardSelectionConsistent()} 가 보장). 템플릿의 실제 보드 일치는
     * 영속 조회가 필요해 검사기(BasicSettingReferenceInspector) 담당.
     */
    @AssertTrue(message = "메인보드를 지정한 경우 BIOS 세팅 템플릿을 1개만 선택할 수 있습니다.")
    public boolean isBasicSettingTemplateCountConsistent() {
        if (processList == null) {
            return true;
        }
        for (AbstractProcessRequest process : processList) {
            if (process instanceof BasicSettingRequest basicSetting
                    && basicSetting.getBoardModel() != null
                    && !basicSetting.getBoardModel().isAuto()
                    && basicSetting.getBiosSettingTemplateIds().size() > 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * 펌웨어 업데이트와 BIOS 설정이 함께 있으면 두 보드 selector 는 동일해야 한다(사용자 확정
     * 2026-07-07 — UI 는 한쪽 선택 시 다른 쪽을 같은 값으로 고정, 여기는 direct POST 안전망).
     */
    @AssertTrue(message = "펌웨어 업데이트와 BIOS 설정 단계는 같은 메인보드 선택을 사용해야 합니다.")
    public boolean isBoardSelectionConsistent() {
        if (processList == null) {
            return true;
        }
        BoardModelSelectionRequest firmwareBoard = null;
        BoardModelSelectionRequest settingBoard = null;
        for (AbstractProcessRequest process : processList) {
            if (process instanceof BasicUpdateRequest firmware) {
                firmwareBoard = firmware.getBoardModel();
            } else if (process instanceof BasicSettingRequest basicSetting) {
                settingBoard = basicSetting.getBoardModel();
            }
        }
        if (firmwareBoard == null || settingBoard == null) {
            return true;
        }
        return firmwareBoard.isAuto() == settingBoard.isAuto()
                && (firmwareBoard.isAuto()
                    || java.util.Objects.equals(firmwareBoard.boardModelId(), settingBoard.boardModelId()));
    }

    /**
     * BIOS 설정은 펌웨어 업데이트와 함께만 넣는다. 템플릿의 값을 대 볼 펌웨어가 굽기 목표 하나로 정해져야 하기 때문이다.
     * 폼은 BIOS 설정을 넣을 때 펌웨어 업데이트를 함께 넣고 제거를 잠근다({@code SettingProcessType.requiredStep}).
     * 여기는 화면을 거치지 않은 요청의 안전망이다.
     */
    @AssertTrue(message = BIOS_SETTING_NEEDS_FIRMWARE_UPDATE)
    public boolean isBiosSettingWithFirmwareUpdate() {
        if (processList == null) {
            return true;
        }
        boolean hasBiosSetting = processList.stream().anyMatch(BasicSettingRequest.class::isInstance);
        return !hasBiosSetting || processList.stream().anyMatch(BasicUpdateRequest.class::isInstance);
    }

    /**
     * U2-3 D7 — 단계 타입당 최대 1개. UI("단계 추가"가 추가된 타입을 비활성)의 서버 선차단이며,
     * DB 의 {@code UNIQUE(definition_id, process_type)} 안전망이 500 으로 새지 않게 400 으로 받는다.
     */
    @AssertTrue(message = "같은 단계 타입은 정의서당 한 번만 추가할 수 있습니다.")
    public boolean isProcessTypeUnique() {
        if (processList == null) {
            return true; // @NotEmpty 위반이 이미 보고된다 — 중복 오류 방지.
        }
        long valid = processList.stream().filter(Objects::nonNull).count();
        long distinct = processList.stream().filter(Objects::nonNull)
                .map(AbstractProcessRequest::processType).distinct().count();
        return valid == distinct;
    }

    /**
     * U4-1-2 (사용자 확정 2026-08-19) · HF32 — OS 설치 단계가 있으면 RAID 구성 단계가 OS 영역 RAID 볼륨을 정의서만으로 정해야 한다.
     * 실행이 그 볼륨의 인벤토리 WWN 으로 설치 디스크를 정하므로(Windows · RHEL 공통) RAID 단계가 없거나 · 묶음이 없거나 · OS 후보가
     * 없거나 · 후보가 전부 직결이면 반드시 실패한다({@code OsVolumeTargetKind.blocksOsInstall}). '우선순위에 따름' 은 우선순위 행이
     * 하나 이상이어야 한다. 단계 간 정합이라 여기서 본다(위 셋과 같은 층). 폼은 같은 분기 · 문구로 제출을 먼저 막는다 — 여기는
     * direct POST 안전망이라 분기 공통 한 문장이다.
     */
    @AssertTrue(message = "OS 설치 단계가 있으면 RAID 구성 단계에서 OS 영역이 될 RAID 묶음(OS 영역 고정, 또는 우선순위에 따름과 우선순위 행)을 정해야 합니다.")
    public boolean isOsVolumeDeterminable() {
        if (processList == null) {
            return true;
        }
        boolean hasOsInstall = processList.stream().anyMatch(OSInstallationRequest.class::isInstance);
        if (!hasOsInstall) {
            return true;
        }
        RaidConfigurationRequest raid = processList.stream()
                .filter(RaidConfigurationRequest.class::isInstance)
                .map(RaidConfigurationRequest.class::cast)
                .findFirst()
                .orElse(null);
        if (RaidConfigurationRequest.osVolumeTargetKindOf(raid).isBlocksOsInstall()) {
            return false;
        }
        return raid.isOsVolumeDeterminable();
    }

    /**
     * U4-1-3 D7 — OS 설치 파티션의 고정 크기 합은 OS 영역 볼륨의 용량 하한을 넘을 수 없다. 하한은 RAID 구성의 OS 후보 묶음이
     * 전부 용량을 직접 지정했을 때만 알 수 있고(자동 탐지 · RAID 구성 없음이면 검사하지 않는다 — 실행 시 E 가 실제 볼륨으로
     * 최종 검사), grow 파티션이 있으면 고정 합이 하한보다 작아야 grow 가 자리를 갖는다. RAID 메타 · 파일시스템 오버헤드는
     * 계산하지 않는 1 차 관문이다. 폼은 안내 줄에 하한과 합을 실시간으로 보이고 초과 시 제출을 막는다.
     */
    @AssertTrue(message = "OS 설치 파티션 크기 합이 OS 영역 볼륨의 최소 용량을 넘습니다. RAID 구성 묶음의 용량, 개수와 파티션 크기를 맞춰야 합니다.")
    public boolean isPartitionsWithinOsVolume() {
        if (processList == null) {
            return true;
        }
        LinuxInstallationRequest install = null;
        RaidConfigurationRequest raid = null;
        for (AbstractProcessRequest process : processList) {
            if (process instanceof LinuxInstallationRequest linux) install = linux;
            else if (process instanceof RaidConfigurationRequest r) raid = r;
        }
        if (install == null || raid == null) {
            return true;
        }
        java.util.OptionalLong bound = raid.osVolumeCapacityLowerBoundBytes();
        if (bound.isEmpty()) {
            return true;
        }
        long fixed = install.fixedPartitionBytes();
        return install.hasGrowPartition() ? fixed < bound.getAsLong() : fixed <= bound.getAsLong();
    }
}
