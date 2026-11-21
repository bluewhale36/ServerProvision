package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSetupDataSnapshot;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SetupData XML 의 저장소 동작. 원본 바이트를 그대로 두고(BOM 보존) 해시를 함께 적는다. */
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
    protected BiosSetupDataSnapshot newUpload(BoardModel board, BiosVersion version, BiosMaterialUpload upload) {
        byte[] content = upload.content();
        return BiosSetupDataSnapshot.uploaded(board, version, upload.at(), upload.uploadedBy(), upload.fileName(),
                upload.itemCount(), sha256(content), content);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없습니다", e);
        }
    }
}
