package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosMaterialRow;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialRepository;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;

import java.util.Optional;

/** 두 종류의 저장소 동작 중 같은 것(조회 · 교체 · 삭제). 종류마다 다른 것은 새 업로드 행을 만드는 일뿐이다. */
public abstract class AbstractBiosMaterialStore<T extends BiosMaterialRow> implements BiosMaterialStore {

    private final BiosMaterialRepository<T> repository;

    protected AbstractBiosMaterialStore(BiosMaterialRepository<T> repository) {
        this.repository = repository;
    }

    /** 업로드 한 건을 이 종류의 새 행으로 만든다. */
    protected abstract T newUpload(BoardModel board, BiosVersion version, BiosMaterialUpload upload);

    @Override
    public Optional<BiosMaterialOrigin> existingOrigin(Long boardModelId, BiosVersion version) {
        return repository.findByBoardModel_IdAndBiosVersion(boardModelId, version).map(BiosMaterialRow::getOrigin);
    }

    @Override
    public void putUpload(BoardModel board, BiosVersion version, BiosMaterialUpload upload) {
        repository.findByBoardModel_IdAndBiosVersion(board.getId(), version).ifPresent(old -> {
            repository.delete(old);
            repository.flush();   // UNIQUE (보드, 버전) — 새 행을 넣기 전에 지운 것을 반영한다
        });
        repository.save(newUpload(board, version, upload));
    }

    @Override
    public BiosMaterialOrigin originOf(Long boardModelId, Long materialId) {
        return find(boardModelId, materialId).getOrigin();
    }

    @Override
    public void delete(Long boardModelId, Long materialId) {
        repository.delete(find(boardModelId, materialId));
    }

    private T find(Long boardModelId, Long materialId) {
        return repository.findByIdAndBoardModel_Id(materialId, boardModelId)
                .orElseThrow(() -> new BiosMaterialNotFoundException(boardModelId, materialId));
    }
}
