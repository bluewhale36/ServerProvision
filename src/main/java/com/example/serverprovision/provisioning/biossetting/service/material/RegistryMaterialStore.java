package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** 속성 JSON 의 저장소 동작. 본문은 UTF-8 문자열로 둔다(LONGTEXT 컬럼). */
@Component
public class RegistryMaterialStore extends AbstractBiosMaterialStore<BiosRegistrySnapshot> {

    private static final String UTF8_BOM = "﻿";

    public RegistryMaterialStore(BiosRegistrySnapshotRepository repository) {
        super(repository);
    }

    @Override
    public BiosMaterialKind kind() {
        return BiosMaterialKind.REGISTRY;
    }

    @Override
    protected BiosRegistrySnapshot newUpload(BoardBIOS bios, BiosMaterialUpload upload) {
        String json = new String(upload.content(), StandardCharsets.UTF_8);
        String body = json.startsWith(UTF8_BOM) ? json.substring(1) : json;
        return BiosRegistrySnapshot.uploaded(bios, upload.at(), upload.uploadedBy(), upload.itemCount(), body);
    }
}
