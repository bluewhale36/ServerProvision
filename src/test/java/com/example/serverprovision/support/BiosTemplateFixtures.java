package com.example.serverprovision.support;

import com.example.serverprovision.provisioning.domain.vo.BiosPageFlags;
import com.example.serverprovision.provisioning.domain.vo.BiosMenuPath;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosAttributeControl;
import com.example.serverprovision.provisioning.domain.BiosControl;
import com.example.serverprovision.provisioning.domain.BiosPage;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.enums.BiosAttributeType;
import com.example.serverprovision.provisioning.domain.enums.BiosComplexHint;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.domain.vo.BiosEnumOption;
import com.example.serverprovision.provisioning.domain.vo.PageId;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * BIOS 세팅 템플릿 테스트의 고정물. 속성, 메뉴, 펌웨어의 자료, 템플릿을 최소 모양으로 만든다.
 * 메뉴는 페이지 하나(Advanced)에 준 속성의 선택 칸을 모두 놓는다. 선택 칸에서 빼야 하는 속성은 {@link #menuPlacing} 으로 고른다.
 */
public final class BiosTemplateFixtures {

    private BiosTemplateFixtures() {
    }

    /** 선택 항목 속성. 첫 인자 뒤의 값들이 허용 값이다. */
    public static BiosAttribute enumAttr(String name, String displayName, String defaultValue, String... options) {
        return new BiosAttribute(BiosAttributeName.of(name), BiosAttributeType.ENUMERATION, displayName, null,
                new BiosMenuPath("./Advanced"), false, false, defaultValue,
                Arrays.stream(options).map(o -> new BiosEnumOption(o, o)).toList(), null, null);
    }

    public static BiosAttribute readOnly(BiosAttribute attr) {
        return new BiosAttribute(attr.name(), attr.type(), attr.displayName(), attr.helpText(), attr.menuPath(), true,
                attr.resetRequired(), attr.defaultValue(), attr.options(), attr.bounds(), attr.passwordLength());
    }

    /** 준 속성 전부가 속성 JSON 에 있고 선택 칸으로도 놓인 메뉴. */
    public static BiosSetupMenu menu(BiosAttribute... attrs) {
        return menuPlacing(List.of(attrs), attrs);
    }

    /**
     * 속성 JSON 에는 {@code attrs} 가 모두 있지만 선택 칸은 {@code placed} 만 놓인 메뉴.
     * 메뉴 XML 에는 그 서버가 보인 설정만 놓이므로 실물에서도 둘이 다르다.
     */
    public static BiosSetupMenu menuPlacing(List<BiosAttribute> placed, BiosAttribute... attrs) {
        Map<BiosAttributeName, BiosAttribute> registry = new LinkedHashMap<>();
        for (BiosAttribute a : attrs) registry.put(a.name(), a);
        List<BiosControl> controls = new ArrayList<>();
        for (BiosAttribute a : placed) controls.add(new BiosAttributeControl(a.name(), BiosComplexHint.NONE));
        BiosPage page = new BiosPage(PageId.of("0x1"), PageId.ROOT, "Advanced", BiosPageFlags.NONE,
                List.copyOf(controls), List.of(), true);
        return new BiosSetupMenu("TEST-BOARD", List.of(PageId.of("0x1")), Map.of(PageId.of("0x1"), page), registry, List.of());
    }

    /** 그 펌웨어의 자료를 연 결과. 출처 표기는 고정물의 업로드 시각이다. */
    public static ResolvedBiosRegistry resolved(BoardBIOS firmware, BiosSetupMenu menu) {
        return ResolvedBiosRegistry.of(menu, BiosVersion.of(firmware.getVersion()), "2026-11-30 업로드");
    }

    /** 문자열 값들. 이름과 값을 번갈아 준다. */
    public static BiosSettingValues values(String... nameAndValue) {
        Map<BiosAttributeName, BiosAttributeValue> entries = new LinkedHashMap<>();
        for (int i = 0; i < nameAndValue.length; i += 2) {
            entries.put(BiosAttributeName.of(nameAndValue[i]), BiosAttributeValue.ofString(nameAndValue[i + 1]));
        }
        return new BiosSettingValues(entries);
    }

    /** 저장된 템플릿. id 를 채우고 호환 펌웨어를 넣는다. */
    public static BiosSettingTemplate template(long id, String name, BoardBIOS base, BiosSettingValues values,
                                               BoardBIOS... compatible) {
        BiosSettingTemplate template = BiosSettingTemplate.builder()
                .name(name).description("설명").baseBios(base).values(values).build();
        ReflectionTestUtils.setField(template, "id", id);
        template.update(name, "설명", values, List.of(compatible));
        return template;
    }
}
