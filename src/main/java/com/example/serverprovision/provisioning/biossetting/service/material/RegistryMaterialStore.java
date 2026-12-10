package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosRegistrySnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 속성 JSON 의 저장소 동작. 본문은 문자열로 둔다(LONGTEXT 컬럼).
 * 손으로 올린 본문은 올리기 서비스가 부호화를 가려 BOM 없는 UTF-8 로 맞춰 넘긴다({@code BiosMaterialKind.storedBody}).
 */
@Component
public class RegistryMaterialStore extends AbstractBiosMaterialStore<BiosRegistrySnapshot> {

    public RegistryMaterialStore(BiosRegistrySnapshotRepository repository) {
        super(repository);
    }

    @Override
    public BiosMaterialKind kind() {
        return BiosMaterialKind.REGISTRY;
    }

    @Override
    protected BiosRegistrySnapshot newUpload(BoardBIOS bios, BiosMaterialUpload upload) {
        return BiosRegistrySnapshot.uploaded(bios, upload.at(), upload.uploadedBy(), upload.itemCount(),
                new String(upload.content(), StandardCharsets.UTF_8));
    }

    @Override
    protected BiosRegistrySnapshot newCapture(BoardBIOS bios, BiosMaterialCapture capture) {
        return BiosRegistrySnapshot.captured(bios, BiosVersion.of(bios.getVersion()), capture.capturedAt(),
                capture.bmcIp(), capture.guestServerId(), capture.itemCount(),
                new String(capture.content(), StandardCharsets.UTF_8));
    }
}
