package com.example.serverprovision.provisioning.setting.controller;

import com.example.serverprovision.global.web.list.ListDateRangeDefaults;
import com.example.serverprovision.provisioning.setting.enums.VdAccessPolicy;
import com.example.serverprovision.provisioning.setting.enums.VdBackgroundInit;
import com.example.serverprovision.provisioning.setting.enums.VdDriveCache;
import com.example.serverprovision.provisioning.setting.enums.VdInitialization;
import com.example.serverprovision.provisioning.setting.enums.VdIoPolicy;
import com.example.serverprovision.provisioning.setting.enums.VdReadPolicy;
import com.example.serverprovision.provisioning.setting.enums.VdStripSize;
import com.example.serverprovision.provisioning.setting.enums.VdWritePolicy;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidUserAccessException;
import com.example.serverprovision.provisioning.setting.dto.request.SettingSaveRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidBiosTemplateSelectionException;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import com.example.serverprovision.provisioning.setting.dto.request.BoardModelSelectionRequest;
import com.example.serverprovision.provisioning.setting.service.FirmwareStepWarnings;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.management.raidcard.enums.RaidLevel;
import com.example.serverprovision.management.raidcard.vo.DrivesPerSpan;
import com.example.serverprovision.provisioning.setting.dto.request.VolumePriorityRuleRequest;
import com.example.serverprovision.provisioning.setting.enums.CapacityOrder;
import com.example.serverprovision.provisioning.setting.enums.DiskCapacityUnit;
import com.example.serverprovision.provisioning.setting.enums.DiskGroupRole;
import com.example.serverprovision.provisioning.setting.enums.DiskCountMode;
import com.example.serverprovision.provisioning.setting.enums.DiskTransportRequirement;
import com.example.serverprovision.provisioning.setting.enums.DiskTypeRequirement;
import com.example.serverprovision.provisioning.setting.enums.FileSystem;
import com.example.serverprovision.provisioning.setting.enums.OSFamily;
import com.example.serverprovision.provisioning.setting.dto.request.RHELOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OsSettingScriptRequest;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.enums.SizeUnit;
import com.example.serverprovision.provisioning.setting.service.SettingQueryService;
import com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery;
import com.example.serverprovision.provisioning.setting.enums.SettingSortField;
import com.example.serverprovision.global.web.list.ListLinks;
import com.example.serverprovision.global.web.list.Paging;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.ModelAttribute;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.LinkedHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;

/**
 * 세팅 정의서 SSR 페이지 (사용자 영역). 쓰기(XHR JSON)는 {@link SettingRestController} 가 담당한다.
 * <ul>
 *   <li>{@code GET /provisioning/setting}           — 목록</li>
 *   <li>{@code GET /provisioning/setting/new}       — 작성 폼 (선택지 Model 적재)</li>
 *   <li>{@code GET /provisioning/setting/{id}}      — 상세</li>
 *   <li>{@code GET /provisioning/setting/{id}/edit} — 수정 폼 (initialSettingJson pre-fill)</li>
 * </ul>
 */
@Controller
@RequestMapping("/provisioning/setting")
@RequiredArgsConstructor
public class SettingController {

    private final SettingQueryService settingQueryService;
    private final ObjectMapper objectMapper;
    private final ListDateRangeDefaults rangeDefaults;   // S8-5 — 생성 일시 기본 범위

    /**
     * 정의서 목록(S8-1) — 조회 띠(GET 폼)의 조건과 쪽을 받아 한 쪽만 그린다.
     *
     * <p>조건은 {@link SettingListQuery} 로 바인딩되고 쪽은 Spring Data 의 {@code Pageable} 리졸버가 정정한다(음수 · 비수치는
     * 기본값, 크기 상한은 {@code spring.data.web.pageable.max-page-size}). 알 수 없는 enum · boolean 값은 바인딩 실패로
     * 400 이 되며 새 분기를 만들지 않는다. {@link ListLinks} 는 쪽 이동 · 초기화 링크의 재료다 — 나머지 상태는 폼이 조립한다.</p>
     */
    @GetMapping
    public String list(@ModelAttribute("query") SettingListQuery requested,
                       @PageableDefault(size = Paging.DEFAULT_SIZE) Pageable pageable,
                       ListLinks links, Model model) {
        java.time.LocalDate today = rangeDefaults.addTo(model);
        SettingListQuery query = requested.withDefaultRange(today);
        model.addAttribute("query", query);
        model.addAttribute("filtered", requested.isFiltered(today));
        model.addAttribute("page", settingQueryService.search(query, pageable));
        model.addAttribute("links", links);
        model.addAttribute("processTypes", SettingProcessType.values());
        model.addAttribute("sortFields", SettingSortField.values());
        model.addAttribute("sortDefault", SettingListQuery.DEFAULT_SORT);
        return "provisioning/setting-list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        addFormOptions(model);
        return "provisioning/setting-new";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable("id") Long id, Model model) {
        model.addAttribute("setting", settingQueryService.findDetail(id));
        return "provisioning/setting-detail";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable("id") Long id, Model model) {
        // PENDING 외 상태의 수정 진입 차단(UI disabled + 서버 가드)은 상태 전이가 실체화되는 U2-2 에서 도입.
        SettingDetailResponse setting = settingQueryService.findDetail(id);
        addFormOptions(model);
        model.addAttribute("setting", setting);
        model.addAttribute("initialSettingJson", buildInitialJson(setting));
        return "provisioning/setting-edit";
    }

    /** OS 설정 카드의 잠금 판정과 스크립트 상한. 저장 가드와 같은 값을 내려 폼이 먼저 막는다(E4-1-b-7). */
    private void addOsSettingOptions(Model model) {
        model.addAttribute("osSettingFamilies", OSFamily.osSettingSupportedNames());
        model.addAttribute("selinuxFamilies", OSFamily.selinuxManagedNames());
        model.addAttribute("osSettingUnsupported", OSFamily.OS_SETTING_UNSUPPORTED);
        model.addAttribute("scriptMaxCount", RHELOSSettingRequest.MAX_SCRIPTS);
        model.addAttribute("scriptMaxBytes", OsSettingScriptRequest.MAX_BYTES);
    }

    /** 일반 사용자 구획의 계정 규칙(HF54). 저장 검사(LinuxAccountRules)와 같은 계열 표지와 문장을 내려 폼이 먼저 막는다. */
    private void addUserAccountRules(Model model) {
        model.addAttribute("firstUserSudoFamilies", OSFamily.firstUserSudoFixedNames());
        model.addAttribute("userPasswordRequiredPattern", InvalidUserAccessException.PASSWORD_REQUIRED_PATTERN);
    }

    /** BIOS 설정 카드가 보이는 문장. 저장 가드, 할당 판정, 상세의 경고와 같은 문장을 내려 폼이 먼저 알린다. */
    private void addBiosSettingNotices(Model model) {
        model.addAttribute("biosSettingNeedsFirmwareUpdate", SettingSaveRequest.BIOS_SETTING_NEEDS_FIRMWARE_UPDATE);
        model.addAttribute("biosNoneBlocksStart", FirmwareStepWarnings.BIOS_NONE_BLOCKS_START);
        model.addAttribute("boardBiosNonePattern", FirmwareStepWarnings.BOARD_BIOS_NONE_PATTERN);
        model.addAttribute("biosTemplateNotDeclaredPattern", BiosTemplateFirmwarePolicy.NOT_DECLARED_PATTERN);
        model.addAttribute("biosTemplatePinnedPattern", BiosTemplateFirmwarePolicy.PINNED_NOT_DECLARED_PATTERN);   // U12
        model.addAttribute("biosTemplateNoneDeclaredPattern", BiosTemplateFirmwarePolicy.NONE_DECLARED_PATTERN);
        model.addAttribute("noBoardChosen", BoardModelSelectionRequest.NO_BOARD_CHOSEN);
        model.addAttribute("firmwareNeedsSingleBoard", BasicUpdateRequest.FIRMWARE_NEEDS_SINGLE_BOARD);
        model.addAttribute("templateMissingPattern", InvalidBiosTemplateSelectionException.MISSING_TEMPLATE_PATTERN);
    }

    /** 작성/수정 폼 공용 선택지 — 단계 타입·보드/OS 옵션·파티션 입력 보조 enum. */
    private void addFormOptions(Model model) {
        // R11 D-R4 — 노출 여부의 SSOT 는 enum 속성. 컨트롤러는 필터만 한다.
        model.addAttribute("processTypes", Arrays.stream(SettingProcessType.values())
                .filter(SettingProcessType::isPaletteExposed).toList());
        model.addAttribute("boardOptions", settingQueryService.findBoardOptions());
        model.addAttribute("osOptions", settingQueryService.findOSOptions());
        addOsSettingOptions(model);
        addUserAccountRules(model);
        // E4-1-a-2 — Windows 설치 이미지 선택지(설치 소스 채집). 소스 미준비면 빈 목록 + Windows 옵션은 installBlockReason 으로 차단.
        model.addAttribute("windowsImageOptions", settingQueryService.findWindowsImageOptions());
        model.addAttribute("biosTemplateOptions", settingQueryService.findBiosTemplateOptions());
        addBiosSettingNotices(model);
        model.addAttribute("timezoneOptions", settingQueryService.findTimezoneOptions());
        model.addAttribute("fileSystems", List.of(FileSystem.values()));
        model.addAttribute("sizeUnits", List.of(SizeUnit.values()));
        // U4-1-1 — 디스크 묶음 규칙 · RAID 카드 선택지. 디스크 수 규칙은 카드 메타의 memberRules 로 폼에 내려간다(R17-1).
        var raidCardOptions = settingQueryService.findRaidCardOptions();
        model.addAttribute("raidCardOptions", raidCardOptions);
        // 판정 재료를 JSON 문자열로도 내린다 — Thymeleaf 의 JS inline 직렬화는 Jackson 2 만 감지해 record 를 {} 로 만들므로
        // initialSettingJson 과 같이 Boot ObjectMapper(Jackson 3)로 서버가 직렬화한 문자열을 넘긴다.
        model.addAttribute("raidCardMetaJson", objectMapper.writeValueAsString(raidCardOptions));
        model.addAttribute("raidLevels", RaidLevel.definableLevels());   // RAID00 · 50 · 60 은 카드 등록 정보로만(R17-2)
        model.addAttribute("diskTypes", List.of(DiskTypeRequirement.values()));
        model.addAttribute("diskTransports", List.of(DiskTransportRequirement.values()));
        model.addAttribute("diskCapacityUnits", List.of(DiskCapacityUnit.values()));
        model.addAttribute("diskCountModes", List.of(DiskCountMode.values()));
        model.addAttribute("drivesPerSpanOptions", DrivesPerSpan.options());   // R17-1 스팬 select
        // U4-1-2 — 역할 · 우선순위 선택지. 기본 우선순위 행은 파라미터가 없어 endpoint 대신 페이지에 한 번 싣는다(D6) —
        // 폼 첫 채움과 '기본 행으로 되돌리기' 가 같은 값을 읽는다. SSOT = VolumePriorityRuleRequest.defaults().
        model.addAttribute("diskGroupRoles", List.of(DiskGroupRole.values()));
        // E3.5-6 — VD 파라미터 8축 선택지(HII 항목 순서). 값 어휘의 SSOT 는 각 enum(cliToken).
        model.addAttribute("vdStripSizes", List.of(VdStripSize.values()));
        model.addAttribute("vdReadPolicies", List.of(VdReadPolicy.values()));
        model.addAttribute("vdWritePolicies", List.of(VdWritePolicy.values()));
        model.addAttribute("vdIoPolicies", List.of(VdIoPolicy.values()));
        model.addAttribute("vdAccessPolicies", List.of(VdAccessPolicy.values()));
        model.addAttribute("vdDriveCaches", List.of(VdDriveCache.values()));
        model.addAttribute("vdBackgroundInits", List.of(VdBackgroundInit.values()));
        model.addAttribute("vdInitializations", List.of(VdInitialization.values()));
        model.addAttribute("capacityOrders", List.of(CapacityOrder.values()));
        model.addAttribute("defaultVolumePrioritiesJson", objectMapper.writeValueAsString(VolumePriorityRuleRequest.defaults()));
        // U4-1-3 — OS 설치 카드의 대상 볼륨 안내 문구(네 분기 + 용량 줄)는 서버가 SSOT — 폼 JS 는 템플릿만 받아 채운다(CP5 F-1).
        model.addAttribute("osVolumeTargetMessagesJson", objectMapper.writeValueAsString(
                com.example.serverprovision.provisioning.setting.dto.response.OsVolumeTarget.messageTemplates()));
    }

    /**
     * 수정 폼 pre-fill JSON — 저장된 계약을 그대로 직렬화하되 <b>비밀번호는 서버 밖으로 내보내지 않는다</b>
     * (기존-유지 플래그로 대체). 직렬화 실패는 우리 데이터의 버그이므로 삼키지 않고 전파한다.
     */
    private String buildInitialJson(SettingDetailResponse setting) {
        // 비밀값 제거는 단계 타입의 다형 훅(withoutSecrets) — 컨트롤러는 타입을 고르지 않는다(E4-1-a-2 D-11).
        List<AbstractProcessRequest> patched = setting.processList().stream()
                .map(AbstractProcessRequest::withoutSecrets)
                .toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", setting.name());
        payload.put("processList", patched);
        // 지정한 펌웨어가 선택지에서 사라졌을 때 폼이 그 이름을 안내에 실을 수 있게 저장된 지정의 버전을 함께 준다
        payload.put("firmwareVersions", Map.of(
                "bios", setting.references().biosVersions(), "bmc", setting.references().bmcVersions()));
        // 저장된 메인보드를 더 고를 수 없게 됐을 때 폼이 그 이름을 안내에 싣는다. 휴지통에 있는 메인보드의 이름도 든다
        payload.put("boardNames", setting.references().boards());
        return objectMapper.writeValueAsString(payload);
    }
}
