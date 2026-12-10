package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 메뉴 XML 의 저장소 동작. 원본 바이트를 그대로 두고(BOM 보존) 해시를 함께 적는다. */
@Component
public class SetupDataMaterialStore extends AbstractBiosMaterialStore<BiosSetupDataSnapshot> {

    public SetupDataMaterialStore(BiosSetupDataSnapshotRepository repository) {
        super(repository);
    }

    @Override
    public BiosMaterialKind kind() {
        return BiosMaterialKind.SETUP_DATA;
    }

    @Override
    protected BiosSetupDataSnapshot newUpload(BoardBIOS bios, BiosMaterialUpload upload) {
        byte[] content = upload.content();
        return BiosSetupDataSnapshot.uploaded(bios, upload.at(), upload.uploadedBy(), upload.fileName(),
                upload.itemCount(), sha256(content), content);
    }

    @Override
    protected BiosSetupDataSnapshot newCapture(BoardBIOS bios, BiosMaterialCapture capture) {
        byte[] content = capture.content();
        return BiosSetupDataSnapshot.captured(bios, BiosVersion.of(bios.getVersion()), capture.capturedAt(),
                capture.bmcIp(), capture.guestServerId(), capture.itemCount(), sha256(content), content);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다", e);
        }
    }
}
