package com.example.serverprovision.provisioning.biossetting.vo;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** {@link BiosVersion} ↔ varchar. 저장된 값은 BMC 보고값일 수 있어 생성자 규칙(비어 있지 않음 · 길이)만 다시 본다. */
@Converter
public class BiosVersionConverter implements AttributeConverter<BiosVersion, String> {

    @Override
    public String convertToDatabaseColumn(BiosVersion attribute) {
        return attribute == null ? null : attribute.value();
    }

    @Override
    public BiosVersion convertToEntityAttribute(String dbData) {
        return dbData == null ? null : BiosVersion.of(dbData);
    }
}
