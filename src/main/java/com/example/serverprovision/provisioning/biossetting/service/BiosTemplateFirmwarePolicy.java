package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosRegistryDifferenceKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.vo.BiosFirmwareCompatibility;
import com.example.serverprovision.provisioning.biossetting.vo.BiosRegistryDifference;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.biossetting.vo.BiosTemplateFitness;
import com.example.serverprovision.provisioning.biossetting.vo.TemplateChoice;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 템플릿과 BIOS 펌웨어 사이의 판정 한 곳. 어느 펌웨어를 기준이나 호환으로 삼을 수 있는지와,
 * 템플릿의 값이 그 펌웨어에 맞는지를 정한다. 선택지의 비활성 사유, 판정 미리 보기, 저장 가드, 할당과 개시의 판정이 함께 부른다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BiosTemplateFirmwarePolicy {

    /**
     * 템플릿이 구울 펌웨어를 기준이나 호환으로 두지 않는다는 문장의 틀. {0} 은 템플릿 이름, {1} 은 펌웨어 버전이다.
     * 정의서 폼도 이 틀을 받아 고른 템플릿마다 채워 보인다.
     */
    public static final String NOT_DECLARED_PATTERN =
            "BIOS 세팅 템플릿({0})이 구울 BIOS 펌웨어({1})를 기준이나 호환으로 두지 않습니다. 템플릿에 호환 펌웨어로 추가해야 합니다.";
    /** {0} 은 메인보드 이름, {1} 은 펌웨어 버전이다. 템플릿이 여럿인 메인보드에서 목표를 선언한 것이 없을 때다(U10). 정의서 폼도 이 틀을 받아 쓴다. */
    public static final String NONE_DECLARED_PATTERN =
            "메인보드({0})의 BIOS 세팅 템플릿 가운데 구울 BIOS 펌웨어({1})를 기준이나 호환으로 둔 것이 없습니다. 그 펌웨어를 선언한 템플릿을 정의서에 더해야 합니다.";
    /** {0} 은 정의서가 지정한 펌웨어 버전이다. 조회 창의 비활성 사유, 정의서 폼의 제출 전 검사, 저장 가드가 같은 문장을 쓴다(U12). */
    public static final String PINNED_NOT_DECLARED_PATTERN =
            "지정한 BIOS 펌웨어({0})를 기준이나 호환으로 두지 않은 템플릿입니다.";
    private static final String LINE_SEPARATOR = " / ";

    private final BiosRegistryResolver registryResolver;

    /**
     * 그 펌웨어를 템플릿의 기준이나 호환으로 새로 삼을 수 없는 사유. 비어 있으면 삼을 수 있다.
     * 휴지통이 아니고 승인됐고 자료 두 가지가 있으며 그 자료를 읽을 수 있어야 한다. 활성 여부와 사용 중단은 보지 않는다.
     * 이 판정을 지난 호출자는 곧바로 그 자료를 연다. 읽을 수 있는지를 여기서 보지 않으면 그 자리에서 예외가 난다.
     */
    @Transactional(readOnly = true)
    public Optional<BiosTemplateFirmwareBlock> eligibilityBlock(BoardBIOS bios) {
        if (bios.isDeleted()) {
            return Optional.of(BiosTemplateFirmwareBlock.IN_TRASH);
        }
        if (!bios.isApproved()) {
            return Optional.of(BiosTemplateFirmwareBlock.NOT_APPROVED);
        }
        if (!registryResolver.hasMaterials(bios)) {
            return Optional.of(BiosTemplateFirmwareBlock.NO_MATERIAL);
        }
        if (registryResolver.hasUnreadableMaterials(bios)) {
            return Optional.of(BiosTemplateFirmwareBlock.UNREADABLE_MATERIAL);
        }
        return Optional.empty();
    }

    /** 템플릿의 값을 그 펌웨어의 속성 JSON 에 대 본 불일치. 비어 있으면 호환이다. 자격이 있는 펌웨어에만 부른다. */
    @Transactional(readOnly = true)
    public List<BiosStaleValue> mismatches(BiosSettingValues values, BoardBIOS firmware) {
        return values.staleAgainst(registryResolver.resolve(firmware).registry());
    }

    /**
     * 그 펌웨어의 자료를 한 번 연다. 자료가 없거나 읽을 수 없으면 빈 값이고 예외를 내지 않는다.
     * 여러 템플릿을 같은 펌웨어에 대 볼 때 한 번만 열어 {@link #mismatchesAgainst} 에 넘긴다.
     */
    @Transactional(readOnly = true)
    public Optional<ResolvedBiosRegistry> readableMaterialsOf(BoardBIOS firmware) {
        return open(firmware).materials();
    }

    /** 템플릿의 값을 열어 둔 자료에 대 본 불일치. 승인 창의 고를 수 있음과 승인 때의 호환 추가가 함께 부른다. */
    public List<BiosStaleValue> mismatchesAgainst(BiosSettingValues values, ResolvedBiosRegistry opened) {
        return values.staleAgainst(opened.registry());
    }

    /**
     * 이미 호환으로 둔 펌웨어가 템플릿의 값과 맞지 않는가. 쓸 수 있는 펌웨어만 대 본다(휴지통, 미승인, 자료 없음은 대 보지 않는다).
     * 템플릿 상세의 불일치 표지와 승인 창의 알림이 함께 부른다.
     */
    @Transactional(readOnly = true)
    public boolean isMismatchedCompatible(BiosSettingValues values, BoardBIOS kept) {
        return isMismatchedCompatible(values, kept, this::readableMaterialsOf);
    }

    /**
     * @param materials 그 펌웨어의 자료를 여는 길. 여러 템플릿이 같은 호환 펌웨어를 둘 때 한 번 연 자료를 다시 쓰게 한다
     */
    @Transactional(readOnly = true)
    public boolean isMismatchedCompatible(BiosSettingValues values, BoardBIOS kept,
                                          Function<BoardBIOS, Optional<ResolvedBiosRegistry>> materials) {
        return eligibilityBlock(kept).isEmpty()
                && materials.apply(kept).map(opened -> !mismatchesAgainst(values, opened).isEmpty()).orElse(false);
    }

    private OpenedMaterials open(BoardBIOS firmware) {
        try {
            return new OpenedMaterials(registryResolver.materialsOf(firmware), false);
        } catch (BiosResourceLoadException unreadable) {
            log.debug("[bios-template] BIOS 자료를 읽을 수 없습니다. biosId={}, 사유={}", firmware.getId(), unreadable.getMessage());
            return new OpenedMaterials(Optional.empty(), true);
        }
    }

    /** 자료를 연 결과. 자료가 없는 것과 있지만 읽을 수 없는 것을 가른다. */
    private record OpenedMaterials(Optional<ResolvedBiosRegistry> materials, boolean unreadable) {
    }

    /**
     * 불일치와 차이를 한 번에 낸다. 차이는 템플릿이 바꾸지 않은 속성만 본다. 바꾸는 속성은 불일치가 이미 말한다.
     *
     * @param values 화면에서 고른 변경분. 아직 하나도 고르지 않았으면 빈 값이다
     */
    @Transactional(readOnly = true)
    public BiosFirmwareCompatibility compatibilityOf(Map<BiosAttributeName, BiosAttribute> baseRegistry,
                                                     Optional<BiosSettingValues> values, BoardBIOS firmware) {
        Map<BiosAttributeName, BiosAttribute> firmwareRegistry = registryResolver.resolve(firmware).registry();
        List<BiosStaleValue> mismatches = values.map(v -> v.staleAgainst(firmwareRegistry)).orElse(List.of());
        Set<BiosAttributeName> changed = values.map(BiosSettingValues::names).orElse(Set.of());
        return new BiosFirmwareCompatibility(mismatches, differences(baseRegistry, firmwareRegistry, changed));
    }

    /**
     * 그 값을 그 펌웨어 위에 적용해도 되는지의 사실. 선언, 자료, 값 순으로 본다. 할당과 개시, 굽기 직전의 판정과 정의서 화면의
     * 경고가 함께 부른다. 예외를 내지 않는다. 굽기 직전의 판정은 굽기 워커 안에서 돌아, 예외가 나면 주기마다 되풀이된다.
     *
     * @param values 적용할 값. 할당은 템플릿의 지금 값을, 개시와 굽기 직전은 할당할 때 복사해 둔 값을 넘긴다
     */
    @Transactional(readOnly = true)
    public BiosTemplateFitness fitnessOf(BiosSettingTemplate template, BiosSettingValues values, BoardBIOS target) {
        if (!template.isBase(target) && !template.isCompatible(target)) {
            return BiosTemplateFitness.undeclared();
        }
        OpenedMaterials opened = open(target);
        if (opened.unreadable()) {
            return BiosTemplateFitness.unreadableMaterials();
        }
        return opened.materials().map(ResolvedBiosRegistry::registry)
                .map(registry -> BiosTemplateFitness.compared(values.staleAgainst(registry).stream()
                        .map(stale -> stale.lineIn(registry))
                        .toList()))
                .orElseGet(BiosTemplateFitness::withoutMaterials);
    }

    /**
     * 선언, 자료, 값 순으로 보아 처음 걸리는 사유. 적용할 수 있으면 비어 있다.
     *
     * @param mismatchSentence 값이 맞지 않을 때의 문장. 할당은 템플릿의 값이라 말하고 개시는 복사해 둔 값이라 말한다
     */
    @Transactional(readOnly = true)
    public Optional<String> blockReason(BiosSettingTemplate template, BiosSettingValues values, BoardBIOS target,
                                        Function<String, String> mismatchSentence) {
        BiosTemplateFitness fitness = fitnessOf(template, values, target);
        String version = target.getVersion();
        return switch (fitness.verdict()) {
            case UNDECLARED -> Optional.of(NOT_DECLARED_PATTERN.replace("{1}", version).replace("{0}", template.getName()));
            case NO_MATERIALS -> Optional.of("구울 BIOS 펌웨어(" + version + ")의 BIOS 자료가 없어 값을 확인할 수 없습니다.");
            case UNREADABLE_MATERIALS -> Optional.of("구울 BIOS 펌웨어(" + version + ")의 BIOS 자료를 읽을 수 없어 값을 확인할 수 없습니다.");
            case COMPARED -> fitness.mismatchLines().isEmpty()
                    ? Optional.empty()
                    : Optional.of(mismatchSentence.apply(String.join(LINE_SEPARATOR, fitness.mismatchLines())));
        };
    }

    /** 템플릿의 지금 값을 그 펌웨어에 적용할 수 없는 사유. 할당 판정과 정의서 상세의 경고가 함께 쓴다. */
    @Transactional(readOnly = true)
    public Optional<String> applyBlockReason(BiosSettingTemplate template, BoardBIOS target) {
        return blockReason(template, template.getValues(), target, lines ->
                "BIOS 세팅 템플릿(" + template.getName() + ")의 값이 구울 BIOS 펌웨어(" + target.getVersion() + ")와 맞지 않습니다: " + lines);
    }

    /**
     * 보드 하나에 BIOS 버전을 지정한 정의서에서 그 템플릿을 고를 수 없는 사유(U12). 지정 펌웨어를 기준이나 호환으로
     * 선언하지 않으면 고를 수 없다. 값은 대 보지 않는다. 조회 창의 비활성 사유와 저장 가드가 함께 부른다.
     */
    public Optional<String> pinnedBlockReason(BiosSettingTemplate template, BoardBIOS pinned) {
        return template.declares(pinned.getId())
                ? Optional.empty()
                : Optional.of(PINNED_NOT_DECLARED_PATTERN.replace("{0}", pinned.getVersion()));
    }

    /**
     * 그 메인보드의 템플릿 가운데 목표 펌웨어를 선언한 것이 없다는 문장(U10). 템플릿이 하나면 지금까지처럼 그 템플릿을 짚고,
     * 여럿이면 메인보드를 짚는다. 여럿일 때는 어느 템플릿에 더할지보다 그 펌웨어용 템플릿이 없다는 사실이 먼저이기 때문이다.
     */
    public String noneDeclaredReason(TemplateChoice choice, BoardBIOS target, String boardModelName) {
        if (choice.candidates().size() == 1) {
            return NOT_DECLARED_PATTERN.replace("{1}", target.getVersion()).replace("{0}", choice.candidates().getFirst().getName());
        }
        return NONE_DECLARED_PATTERN.replace("{1}", target.getVersion()).replace("{0}", boardModelName);
    }

    /** 호환 펌웨어와 맞지 않는 값이 있어 저장할 수 없다는 문장. [저장] 의 비활성 사유와 서버 409 가 함께 쓴다. */
    public String mismatchReason(BoardBIOS firmware) {
        return "호환 펌웨어(" + firmware.getVersion() + ")와 맞지 않는 값이 있습니다. 값을 되돌리거나 그 펌웨어를 호환에서 제거해야 합니다.";
    }

    private static List<BiosRegistryDifference> differences(Map<BiosAttributeName, BiosAttribute> baseRegistry,
                                                            Map<BiosAttributeName, BiosAttribute> firmwareRegistry,
                                                            Set<BiosAttributeName> changed) {
        Set<BiosAttributeName> names = new LinkedHashSet<>(baseRegistry.keySet());
        names.addAll(firmwareRegistry.keySet());
        List<BiosRegistryDifference> found = new ArrayList<>();
        for (BiosAttributeName name : names) {
            BiosAttribute base = baseRegistry.get(name);
            BiosAttribute firmware = firmwareRegistry.get(name);
            if (changed.contains(name) || !(templatable(base) || templatable(firmware))) {
                continue;
            }
            for (BiosRegistryDifferenceKind kind : BiosRegistryDifferenceKind.values()) {
                kind.between(name, base, firmware).ifPresent(found::add);
            }
        }
        return found;
    }

    /** 템플릿에 담을 수 있는 종류의 속성인가. 비밀번호 같은 종류는 편집 화면에 나오지 않아 차이도 보이지 않는다. */
    private static boolean templatable(BiosAttribute attr) {
        return attr != null && attr.type().templatable();
    }
}
