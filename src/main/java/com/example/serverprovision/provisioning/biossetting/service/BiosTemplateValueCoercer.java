package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.BiosSetupMenu;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import com.example.serverprovision.provisioning.exception.InvalidBiosValueException;
import com.example.serverprovision.provisioning.exception.UnknownBiosAttributeException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 편집 화면이 보낸 변경분(속성 이름과 폼 문자열)을 기준 펌웨어의 자료로 검증하고 타입을 입힌다.
 * 저장과 호환 판정 미리 보기가 같은 규칙을 쓰도록 한 곳에 둔다. 검증과 변환은 {@code BiosAttributeType} 상수가 한다.
 */
@Component
public class BiosTemplateValueCoercer {

    /** 저장용. 유효한 변경분이 하나도 없으면 400 이다. */
    public BiosSettingValues coerce(BiosSetupMenu menu, Map<String, String> attributes) {
        return coerceIfAny(menu, attributes).orElseThrow(InvalidBiosValueException::emptyDiff);
    }

    /** 미리 보기용. 유효한 변경분이 없으면 빈 값이다. 화면은 값을 고르기 전에도 판정을 묻는다. */
    public Optional<BiosSettingValues> coerceIfAny(BiosSetupMenu menu, Map<String, String> attributes) {
        Map<BiosAttributeName, BiosAttributeValue> coerced = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            BiosAttribute attr = requireAttribute(menu, entry.getKey());
            if (attr.readOnly()) {
                continue; // 화면이 보내지 않는 값이다. 직접 보낸 요청은 조용히 뺀다
            }
            if (!attr.type().templatable()) {
                throw InvalidBiosValueException.notTemplatable(attr.name());
            }
            attr.type().validate(attr, entry.getValue());
            coerced.put(attr.name(), attr.type().coerce(attr, entry.getValue()));
        }
        return coerced.isEmpty() ? Optional.empty() : Optional.of(new BiosSettingValues(coerced));
    }

    private static BiosAttribute requireAttribute(BiosSetupMenu menu, String key) {
        if (key == null || key.isBlank()) {
            throw InvalidBiosValueException.blankKey();
        }
        BiosAttributeName name = BiosAttributeName.of(key);
        return menu.attribute(name).orElseThrow(() -> new UnknownBiosAttributeException(name));
    }
}
