package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** 레지스트리 JSON 의 저장소 동작. 본문은 UTF-8 문자열로 둔다(채집본과 같은 LONGTEXT 컬럼). */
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
    protected BiosRegistrySnapshot newUpload(BoardModel board, BiosVersion version, BiosMaterialUpload upload) {
        String json = new String(upload.content(), StandardCharsets.UTF_8);
        String body = json.startsWith(UTF8_BOM) ? json.substring(1) : json;
        return BiosRegistrySnapshot.uploaded(board, version, upload.at(), upload.uploadedBy(), upload.itemCount(), body);
    }
}
