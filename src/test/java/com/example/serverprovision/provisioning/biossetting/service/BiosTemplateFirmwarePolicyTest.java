package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistryDifferenceKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosStaleKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.vo.BiosFirmwareCompatibility;
import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryDifference;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.BiosTemplateFitness;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.PasswordLength;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.AT;
import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.firmware;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 템플릿과 BIOS 펌웨어 사이의 판정. 어느 펌웨어를 기준이나 호환으로 삼을 수 있는지와,
 * 템플릿의 값이 그 펌웨어에 맞는지, 바꾸지 않은 속성이 기준과 어떻게 다른지를 본다.
 * 데이터는 plan 의 미리 보기와 같은 꼴이다(F30 기준, F31 과 F32 가 조금씩 다르다).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BiosTemplateFirmwarePolicyTest {

    @Mock BiosRegistryResolver registryResolver;
    @InjectMocks BiosTemplateFirmwarePolicy policy;

    private final BoardModel board = board(1L, "MS04-CE0");
    private final BoardBIOS f31 = approvedFirmware(11L, board, "F31");
    private final BoardBIOS f32 = approvedFirmware(12L, board, "F32");

    private static BiosAttribute attr(String name, String displayName, String defaultValue, String... options) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.ENUMERATION, displayName, null, null,
                false, false, defaultValue, Arrays.stream(options).map(o -> new BiosEnumOption(o, o)).toList(), null, null);
    }

    private static Map<BiosAttributeName, BiosAttribute> registry(BiosAttribute... attrs) {
        Map<BiosAttributeName, BiosAttribute> registry = new LinkedHashMap<>();
        for (BiosAttribute a : attrs) registry.put(a.name(), a);
        return registry;
    }

    /** 기준 F30 의 속성 JSON. */
    private static Map<BiosAttributeName, BiosAttribute> f30Registry() {
        return registry(
                attr("SpeedStep", "SpeedStep", "Enabled", "Enabled", "Disabled"),
                attr("TurboMode", "Turbo Mode", "Enabled", "Enabled", "Disabled"),
                attr("VTd", "Intel VT-d", "Enabled", "Enabled", "Disabled"),
                attr("BootMode", "Boot Mode", "UEFI", "UEFI", "Legacy"),
                attr("QuietBoot", "Quiet Boot", "Enabled", "Enabled", "Disabled"));
    }

    private void registryOf(BoardBIOS firmware, Map<BiosAttributeName, BiosAttribute> registry) {
        BiosSetupMenu menu = new BiosSetupMenu("MS04-CE0", List.of(), Map.of(), registry, List.of());
        given(registryResolver.resolve(firmware))
                .willReturn(ResolvedBiosRegistry.of(menu, BiosVersion.of(firmware.getVersion()), "2026-11-30 업로드"));
    }

    /** F31: Boot Mode 는 UEFI 하나, Quiet Boot 의 기본값은 Disabled, Patrol Scrub 이 더 있다. */
    private void f31Differs() {
        registryOf(f31, registry(
                attr("SpeedStep", "SpeedStep", "Enabled", "Enabled", "Disabled"),
                attr("TurboMode", "Turbo Mode", "Enabled", "Enabled", "Disabled"),
                attr("VTd", "Intel VT-d", "Enabled", "Enabled", "Disabled"),
                attr("BootMode", "Boot Mode", "UEFI", "UEFI"),
                attr("QuietBoot", "Quiet Boot", "Disabled", "Enabled", "Disabled"),
                attr("PatrolScrub", "Patrol Scrub", "Disabled", "Enabled", "Disabled")));
    }

    /** F32: SpeedStep 과 Turbo Mode 의 값 표기가 Enable, Disable 이다. */
    private void f32Differs() {
        registryOf(f32, registry(
                attr("SpeedStep", "SpeedStep", "Enable", "Enable", "Disable"),
                attr("TurboMode", "Turbo Mode", "Enable", "Enable", "Disable"),
                attr("VTd", "Intel VT-d", "Enabled", "Enabled", "Disabled"),
                attr("BootMode", "Boot Mode", "UEFI", "UEFI", "Legacy"),
                attr("QuietBoot", "Quiet Boot", "Enabled", "Enabled", "Disabled")));
    }

    private static BiosSettingValues values(String... kv) {
        Map<BiosAttributeName, BiosAttributeValue> entries = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            entries.put(BiosAttributeName.of(kv[i]), BiosAttributeValue.ofString(kv[i + 1]));
        }
        return new BiosSettingValues(entries);
    }

    /* ─────────────────────────── 자격 ─────────────────────────── */

    @Test
    @DisplayName("자격: 휴지통이 아니고 승인됐고 자료가 있으면 고를 수 있다. 비활성과 사용 중단은 막지 않는다")
    void eligible_whenApprovedLiveWithMaterials() {
        BoardBIOS disabledDeprecated = BoardBIOS.builder().id(13L).boardModel(board).name("BIOS F29").version("F29")
                .versionRank(3).isEnabled(false).isDeprecated(true).isDeleted(false).build();
        disabledDeprecated.approve("root", AT);
        given(registryResolver.hasMaterials(any())).willReturn(true);

        assertThat(policy.eligibilityBlock(f31)).isEmpty();
        assertThat(policy.eligibilityBlock(disabledDeprecated)).isEmpty();
    }

    @Test
    @DisplayName("자격: 휴지통의 펌웨어는 고를 수 없다. 승인돼 있어도 그렇다")
    void trashed_isBlocked() {
        BoardBIOS trashed = BoardBIOS.builder().id(14L).boardModel(board).name("BIOS R25").version("R25")
                .versionRank(4).isEnabled(true).isDeleted(true).build();
        trashed.approve("root", AT);

        assertThat(policy.eligibilityBlock(trashed)).contains(BiosTemplateFirmwareBlock.IN_TRASH);
        assertThat(BiosTemplateFirmwareBlock.IN_TRASH.message()).isEqualTo("휴지통에 있는 펌웨어는 고를 수 없습니다.");
    }

    @Test
    @DisplayName("자격: 승인되지 않은 펌웨어는 고를 수 없고, 그 자료가 있는지도 묻지 않는다")
    void unapproved_isBlocked() {
        BoardBIOS unverified = firmware(15L, board, "F29");

        assertThat(policy.eligibilityBlock(unverified)).contains(BiosTemplateFirmwareBlock.NOT_APPROVED);
        assertThat(BiosTemplateFirmwareBlock.NOT_APPROVED.message()).isEqualTo("승인되지 않은 펌웨어는 고를 수 없습니다.");
        verify(registryResolver, never()).hasMaterials(any());
    }

    @Test
    @DisplayName("자격: 승인됐는데 자료가 없는 펌웨어는 고를 수 없다")
    void approvedWithoutMaterials_isBlocked() {
        given(registryResolver.hasMaterials(f31)).willReturn(false);

        assertThat(policy.eligibilityBlock(f31)).contains(BiosTemplateFirmwareBlock.NO_MATERIAL);
    }

    @Test
    @DisplayName("자격: 승인됐고 자료도 있지만 그 자료를 읽을 수 없는 펌웨어는 고를 수 없다. 예외를 내지 않는다")
    void approvedWithUnreadableMaterials_isBlocked() {
        given(registryResolver.hasMaterials(f31)).willReturn(true);
        given(registryResolver.hasUnreadableMaterials(f31)).willReturn(true);

        assertThat(policy.eligibilityBlock(f31)).contains(BiosTemplateFirmwareBlock.UNREADABLE_MATERIAL);
        assertThat(BiosTemplateFirmwareBlock.UNREADABLE_MATERIAL.message())
                .isEqualTo("BIOS 자료를 읽을 수 없는 펌웨어는 고를 수 없습니다.");
        assertThat(BiosTemplateFirmwareBlock.UNREADABLE_MATERIAL.baseMessage())
                .isEqualTo("기준 펌웨어의 BIOS 자료를 읽을 수 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다.");
    }

    @Test
    @DisplayName("기준 펌웨어가 그 상태가 됐을 때의 사유에는 다음에 할 일이 실린다")
    void baseMessages() {
        assertThat(BiosTemplateFirmwareBlock.IN_TRASH.baseMessage())
                .isEqualTo("기준 펌웨어가 휴지통에 있어 수정할 수 없습니다. 기준 펌웨어를 복구하거나 다른 펌웨어를 기준으로 복제해야 합니다.");
        assertThat(BiosTemplateFirmwareBlock.NOT_APPROVED.baseMessage())
                .isEqualTo("기준 펌웨어가 승인되지 않은 상태라 수정할 수 없습니다. 기준 펌웨어를 승인하거나 다른 펌웨어를 기준으로 복제해야 합니다.");
        assertThat(BiosTemplateFirmwareBlock.NO_MATERIAL.baseMessage())
                .isEqualTo("기준 펌웨어의 BIOS 자료가 없어 수정할 수 없습니다. 다른 펌웨어를 기준으로 복제해야 합니다.");
    }

    /* ─────────────────────────── 불일치 ─────────────────────────── */

    @Test
    @DisplayName("불일치: 템플릿이 바꾸는 속성의 값이 그 펌웨어에서도 허용 값이면 호환이다")
    void mismatches_emptyWhenValuesFit() {
        f31Differs();

        assertThat(policy.mismatches(values("SpeedStep", "Disabled", "VTd", "Disabled"), f31)).isEmpty();
    }

    @Test
    @DisplayName("불일치: 값 표기가 다른 펌웨어는 허용 값과 함께 걸린다")
    void mismatches_valueNotAllowed() {
        f32Differs();

        List<BiosStaleValue> mismatches = policy.mismatches(values("SpeedStep", "Disabled", "VTd", "Disabled"), f32);

        assertThat(mismatches).singleElement().satisfies(stale -> {
            assertThat(stale.kind()).isEqualTo(BiosStaleKind.VALUE_NOT_ALLOWED);
            assertThat(stale.message()).isEqualTo("SpeedStep = Disabled(허용 값: Enable, Disable)");
        });
    }

    @Test
    @DisplayName("불일치: 그 펌웨어에 없는 속성과 읽기 전용인 속성도 걸린다")
    void mismatches_missingAndReadOnly() {
        BiosAttribute readOnlyVtd = new BiosAttribute(BiosAttributeName.of("VTd"), BiosAttributeType.ENUMERATION,
                "Intel VT-d", null, null, true, false, "Enabled",
                List.of(new BiosEnumOption("Enabled", "Enabled"), new BiosEnumOption("Disabled", "Disabled")), null, null);
        registryOf(f31, registry(readOnlyVtd));

        List<BiosStaleValue> mismatches = policy.mismatches(values("SpeedStep", "Disabled", "VTd", "Disabled"), f31);

        assertThat(mismatches).extracting(BiosStaleValue::kind)
                .containsExactly(BiosStaleKind.MISSING_ATTRIBUTE, BiosStaleKind.READ_ONLY);
    }

    /* ─────────────────────────── 차이 ─────────────────────────── */

    @Test
    @DisplayName("차이: 템플릿이 바꾸지 않은 속성만 본다. F31 은 허용 값, 기본값, 이 펌웨어에만 있는 항목 3 건이다")
    void differences_onlyUntouchedAttributes() {
        f31Differs();

        BiosFirmwareCompatibility result = policy.compatibilityOf(
                f30Registry(), Optional.of(values("SpeedStep", "Disabled", "VTd", "Disabled")), f31);

        assertThat(result.compatible()).isTrue();
        assertThat(result.differences())
                .extracting(d -> d.name().value(), BiosRegistryDifference::kind)
                .containsExactly(
                        tuple("BootMode", BiosRegistryDifferenceKind.ALLOWED_VALUES),
                        tuple("QuietBoot", BiosRegistryDifferenceKind.DEFAULT_VALUE),
                        tuple("PatrolScrub", BiosRegistryDifferenceKind.ONLY_IN_FIRMWARE));
    }

    @Test
    @DisplayName("차이: 템플릿이 바꾸는 속성은 차이에 나오지 않는다. 그 속성은 불일치가 말한다")
    void differences_excludeChangedAttributes() {
        f31Differs();

        BiosFirmwareCompatibility result = policy.compatibilityOf(
                f30Registry(), Optional.of(values("BootMode", "Legacy")), f31);

        assertThat(result.compatible()).isFalse();
        assertThat(result.mismatches()).extracting(BiosStaleValue::message)
                .containsExactly("BootMode = Legacy(허용 값: UEFI)");
        assertThat(result.differences()).extracting(d -> d.name().value())
                .containsExactly("QuietBoot", "PatrolScrub");
    }

    @Test
    @DisplayName("차이: 값을 아직 하나도 고르지 않았으면 불일치는 없고 차이는 속성 전체에서 본다")
    void differences_withoutAnyValue() {
        f32Differs();

        BiosFirmwareCompatibility result = policy.compatibilityOf(f30Registry(), Optional.empty(), f32);

        assertThat(result.mismatches()).isEmpty();
        assertThat(result.differences())
                .extracting(d -> d.name().value(), BiosRegistryDifference::kind)
                .containsExactly(
                        tuple("SpeedStep", BiosRegistryDifferenceKind.ALLOWED_VALUES),
                        tuple("SpeedStep", BiosRegistryDifferenceKind.DEFAULT_VALUE),
                        tuple("TurboMode", BiosRegistryDifferenceKind.ALLOWED_VALUES),
                        tuple("TurboMode", BiosRegistryDifferenceKind.DEFAULT_VALUE));
    }

    @Test
    @DisplayName("차이: 템플릿에 담을 수 없는 종류(비밀번호)의 속성은 보지 않는다")
    void differences_skipNonTemplatableTypes() {
        BiosAttribute password = new BiosAttribute(BiosAttributeName.of("AdminPw"), BiosAttributeType.PASSWORD,
                "Administrator Password", null, null, false, false, null, List.of(), null, new PasswordLength(8, 20));
        Map<BiosAttributeName, BiosAttribute> withPassword = f30Registry();
        withPassword.put(password.name(), password);
        registryOf(f31, f30Registry());

        assertThat(policy.compatibilityOf(withPassword, Optional.empty(), f31).differences()).isEmpty();
    }

    @Test
    @DisplayName("저장을 막는 문장은 펌웨어 버전을 괄호에 넣어 조사가 버전에 따라 달라지지 않게 한다")
    void mismatchReason() {
        assertThat(policy.mismatchReason(f31))
                .isEqualTo("호환 펌웨어(F31)와 맞지 않는 값이 있습니다. 값을 되돌리거나 그 펌웨어를 호환에서 제거해야 합니다.");
    }

    /* ─────────────────────────── 적용할 수 있는가(할당, 개시, 정의서 상세) ─────────────────────────── */

    private void materialsOf(BoardBIOS firmware, Map<BiosAttributeName, BiosAttribute> registry) {
        BiosSetupMenu menu = new BiosSetupMenu("MS04-CE0", List.of(), Map.of(), registry, List.of());
        given(registryResolver.materialsOf(firmware)).willReturn(Optional.of(
                ResolvedBiosRegistry.of(menu, BiosVersion.of(firmware.getVersion()), "2026-11-30 업로드")));
    }

    /** F32 의 자료: SpeedStep 과 Turbo Mode 의 값 표기가 Enable, Disable 이다. */
    private void f32Materials() {
        materialsOf(f32, registry(
                attr("SpeedStep", "SpeedStep", "Enable", "Enable", "Disable"),
                attr("TurboMode", "Turbo Mode", "Enable", "Enable", "Disable")));
    }

    @Test
    @DisplayName("적용: 템플릿이 그 펌웨어를 기준이나 호환으로 두지 않으면 선언이 없다고 답하고 값은 대 보지 않는다")
    void fitness_undeclared_doesNotCompareValues() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disabled"));

        BiosTemplateFitness fitness = policy.fitnessOf(template, template.getValues(), f32);

        assertThat(fitness.declared()).isFalse();
        assertThat(fitness.fits()).isFalse();
        verify(registryResolver, never()).materialsOf(any());
    }

    @Test
    @DisplayName("적용: 기준 펌웨어와 호환 펌웨어는 선언이 있다. 값이 맞으면 적용할 수 있다")
    void fitness_declaredAndFits() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disable"), f32);
        materialsOf(f31, registry(attr("TurboMode", "Turbo Mode", "Enable", "Enable", "Disable")));
        f32Materials();

        assertThat(policy.fitnessOf(template, template.getValues(), f31).fits()).isTrue();
        assertThat(policy.fitnessOf(template, template.getValues(), f32).fits()).isTrue();
    }

    @Test
    @DisplayName("적용: 넘겨받은 값으로 대 본다. 맞지 않는 값은 화면 이름, 속성 이름, 사유를 이은 한 줄이 된다")
    void fitness_comparesGivenValues() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disable"), f32);
        f32Materials();

        BiosTemplateFitness frozen = policy.fitnessOf(template, values("TurboMode", "Disabled", "Gone0001", "x"), f32);

        assertThat(frozen.verdict()).isEqualTo(BiosTemplateFitness.Verdict.COMPARED);
        assertThat(frozen.mismatchLines()).containsExactly(
                "Turbo Mode TurboMode Disabled(허용 값: Enable, Disable)",
                "Gone0001 이 BIOS 에 없는 항목");
    }

    @Test
    @DisplayName("적용: 선언은 있는데 그 펌웨어의 자료가 없으면 대 보지 못했다고 답한다")
    void fitness_withoutMaterials() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disable"), f32);
        given(registryResolver.materialsOf(f32)).willReturn(Optional.empty());

        BiosTemplateFitness fitness = policy.fitnessOf(template, template.getValues(), f32);

        assertThat(fitness.verdict()).isEqualTo(BiosTemplateFitness.Verdict.NO_MATERIALS);
        assertThat(fitness.declared()).isTrue();
        assertThat(fitness.fits()).isFalse();
    }

    @Test
    @DisplayName("적용: 그 펌웨어의 자료를 읽을 수 없으면 예외를 내지 않고 읽을 수 없다고 답한다. 사유의 문장도 그렇게 말한다")
    void fitness_unreadableMaterials_answersInsteadOfThrowing() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disable"), f32);
        given(registryResolver.materialsOf(f32)).willThrow(new BiosResourceLoadException("BIOS 자료 해석 실패"));

        BiosTemplateFitness fitness = policy.fitnessOf(template, template.getValues(), f32);

        assertThat(fitness.verdict()).isEqualTo(BiosTemplateFitness.Verdict.UNREADABLE_MATERIALS);
        assertThat(fitness.fits()).isFalse();
        assertThat(policy.blockReason(template, template.getValues(), f32, lines -> "값: " + lines))
                .contains("구울 BIOS 펌웨어(F32)의 BIOS 자료를 읽을 수 없어 값을 확인할 수 없습니다.");
    }

    @Test
    @DisplayName("사유: 선언, 자료, 값의 순서로 처음 걸리는 것 하나를 낸다. 값의 문장은 부르는 쪽이 정한다")
    void blockReason_order() {
        BiosSettingTemplate undeclared = template(1L, "표준 BIOS", f31, values("TurboMode", "Disabled"));
        BiosSettingTemplate declared = template(2L, "표준 BIOS", f31, values("TurboMode", "Disabled"), f32);

        assertThat(policy.blockReason(undeclared, undeclared.getValues(), f32, lines -> "값: " + lines)).contains(
                "BIOS 세팅 템플릿(표준 BIOS)이 구울 BIOS 펌웨어(F32)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.");

        given(registryResolver.materialsOf(f32)).willReturn(Optional.empty());
        assertThat(policy.blockReason(declared, declared.getValues(), f32, lines -> "값: " + lines))
                .contains("구울 BIOS 펌웨어(F32)의 BIOS 자료가 없어 값을 확인할 수 없습니다.");

        f32Materials();
        assertThat(policy.blockReason(declared, declared.getValues(), f32, lines -> "값: " + lines))
                .contains("값: Turbo Mode TurboMode Disabled(허용 값: Enable, Disable)");
        assertThat(policy.blockReason(declared, values("TurboMode", "Disable"), f32, lines -> "값: " + lines)).isEmpty();
    }

    @Test
    @DisplayName("사유: 템플릿의 지금 값으로 본 문장. 여러 값이 맞지 않으면 빗금으로 잇는다")
    void applyBlockReason_usesTemplateValues() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31,
                values("TurboMode", "Disabled", "SpeedStep", "Disabled"), f32);
        f32Materials();

        assertThat(policy.applyBlockReason(template, f32)).contains(
                "BIOS 세팅 템플릿(표준 BIOS)의 값이 구울 BIOS 펌웨어(F32)와 맞지 않습니다: "
                        + "Turbo Mode TurboMode Disabled(허용 값: Enable, Disable) / SpeedStep SpeedStep Disabled(허용 값: Enable, Disable)");
    }

    @Test
    @DisplayName("사유: 템플릿 이름에 틀의 자리 표시와 같은 글자가 있어도 문장이 깨지지 않는다")
    void notDeclared_templateNameWithPlaceholderText() {
        BiosSettingTemplate template = template(1L, "표준 {1} BIOS", f31, values("TurboMode", "Disabled"));

        assertThat(policy.blockReason(template, template.getValues(), f32, lines -> lines)).contains(
                "BIOS 세팅 템플릿(표준 {1} BIOS)이 구울 BIOS 펌웨어(F32)를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.");
    }

    /* ─────────────────────────── 열어 둔 자료로 대 보기(S25-6) ─────────────────────────── */

    private static BiosSettingValues bootModeLegacy() {
        return new BiosSettingValues(Map.of(BiosAttributeName.of("BootMode"), BiosAttributeValue.ofString("Legacy")));
    }

    @Test
    @DisplayName("자료를 한 번 연다: 읽히면 그 자료, 없으면 빈 값, 읽을 수 없어도 예외 없이 빈 값이다")
    void readableMaterialsOf() {
        materialsOf(f31, f30Registry());
        given(registryResolver.materialsOf(f32)).willThrow(new BiosResourceLoadException("해석 실패"));
        BoardBIOS without = approvedFirmware(13L, board, "F33");
        given(registryResolver.materialsOf(without)).willReturn(Optional.empty());

        assertThat(policy.readableMaterialsOf(f31)).isPresent();
        assertThat(policy.readableMaterialsOf(f32)).isEmpty();
        assertThat(policy.readableMaterialsOf(without)).isEmpty();
    }

    @Test
    @DisplayName("열어 둔 자료로 대 보기: 그 펌웨어가 받지 않는 값이 불일치로 나온다")
    void mismatchesAgainstOpened() {
        materialsOf(f31, registry(attr("BootMode", "Boot Mode", "UEFI", "UEFI")));
        materialsOf(f32, f30Registry());

        assertThat(policy.mismatchesAgainst(bootModeLegacy(), policy.readableMaterialsOf(f31).orElseThrow())).hasSize(1);
        assertThat(policy.mismatchesAgainst(bootModeLegacy(), policy.readableMaterialsOf(f32).orElseThrow())).isEmpty();
    }

    @Test
    @DisplayName("맞지 않는 호환 펌웨어: 쓸 수 있는 펌웨어만 대 본다. 승인이 취소됐거나 자료가 없거나 읽을 수 없으면 맞지 않다고 하지 않는다")
    void isMismatchedCompatible() {
        given(registryResolver.hasMaterials(f31)).willReturn(true);
        materialsOf(f31, registry(attr("BootMode", "Boot Mode", "UEFI", "UEFI")));
        assertThat(policy.isMismatchedCompatible(bootModeLegacy(), f31)).isTrue();

        BoardBIOS revoked = approvedFirmware(14L, board, "F29");
        revoked.revokeApproval("root", com.example.serverprovision.support.BiosMaterialFixtures.AT);
        assertThat(policy.isMismatchedCompatible(bootModeLegacy(), revoked)).isFalse();

        given(registryResolver.hasMaterials(f32)).willReturn(false);
        assertThat(policy.isMismatchedCompatible(bootModeLegacy(), f32)).isFalse();

        BoardBIOS unreadable = approvedFirmware(15L, board, "F28");
        given(registryResolver.hasMaterials(unreadable)).willReturn(true);
        given(registryResolver.materialsOf(unreadable)).willThrow(new BiosResourceLoadException("해석 실패"));
        assertThat(policy.isMismatchedCompatible(bootModeLegacy(), unreadable)).isFalse();
    }

    @Test
    @DisplayName("U12 pinnedBlockReason : 지정 펌웨어를 기준이나 호환으로 두면 고를 수 있고, 두지 않으면 지정 버전을 짚는 사유")
    void pinnedBlockReason_declaredOrNot() {
        BiosSettingTemplate template = template(1L, "표준 BIOS", f31, values("TurboMode", "Disable"));
        assertThat(policy.pinnedBlockReason(template, f31)).isEmpty();
        assertThat(policy.pinnedBlockReason(template, f32))
                .hasValue("지정한 BIOS 펌웨어(F32)를 기준이나 호환으로 두지 않은 템플릿입니다.");

        BiosSettingTemplate withCompatible = template(2L, "호환 포함", f31, values("TurboMode", "Disable"), f32);
        assertThat(policy.pinnedBlockReason(withCompatible, f32)).isEmpty();
    }
}
