package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;

import java.util.Optional;

/**
 * BIOS 자료 한 종류의 저장소 동작. 속성 JSON 과 메뉴 XML 이 서로 다른 테이블이라 종류마다 구현이 하나씩 있고,
 * 올리기와 지우기 서비스는 종류로 구현을 고를 뿐 분기하지 않는다.
 */
public interface BiosMaterialStore {

    BiosMaterialKind kind();

    /** 이 펌웨어에 이미 있는 행의 출처. */
    Optional<BiosMaterialOrigin> existingOrigin(Long boardBiosId);

    /** 이 펌웨어에 있던 행을 지우고 손으로 올린 새 행을 넣는다(행은 불변). */
    void putUpload(BoardBIOS bios, BiosMaterialUpload upload);

    /** 이 펌웨어에 있던 행을 지우고 BMC 에서 받은 새 행을 넣는다. 있던 행의 출처는 가리지 않는다. */
    void putCapture(BoardBIOS bios, BiosMaterialCapture capture);

    /** 이 펌웨어의 행을 지운다. 없으면 {@code BiosMaterialNotFoundException}. */
    void delete(Long boardBiosId);
}
