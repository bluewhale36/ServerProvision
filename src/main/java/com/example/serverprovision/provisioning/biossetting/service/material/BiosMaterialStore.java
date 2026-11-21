package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialKind;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;

import java.util.Optional;

/**
 * BIOS 자료 한 종류의 저장소 동작(S23-2-1). 레지스트리와 메뉴 자료가 서로 다른 테이블이라 종류마다 구현이 하나씩 있고,
 * 업로드 · 삭제 서비스는 종류로 구현을 고를 뿐 분기하지 않는다.
 */
public interface BiosMaterialStore {

    BiosMaterialKind kind();

    /** 같은 (보드, 버전)에 이미 있는 행의 출처. */
    Optional<BiosMaterialOrigin> existingOrigin(Long boardModelId, BiosVersion version);

    /** 같은 (보드, 버전)의 업로드본이 있으면 지우고 새 업로드본을 넣는다(행은 불변). */
    void putUpload(BoardModel board, BiosVersion version, BiosMaterialUpload upload);

    /** 이 보드의 그 행의 출처. 없거나 다른 보드의 행이면 {@code BiosMaterialNotFoundException}. */
    BiosMaterialOrigin originOf(Long boardModelId, Long materialId);

    void delete(Long boardModelId, Long materialId);
}
