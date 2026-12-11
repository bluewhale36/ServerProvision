package com.example.serverprovision.provisioning.biossetting.service.material;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.provisioning.biossetting.entity.BiosMaterialRow;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.exception.BiosMaterialNotFoundException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosMaterialRepository;

import java.util.Optional;

/** 두 종류의 저장소 동작 중 같은 것(조회, 교체, 삭제). 종류마다 다른 것은 새 행을 만드는 일뿐이다. */
public abstract class AbstractBiosMaterialStore<T extends BiosMaterialRow> implements BiosMaterialStore {

    private final BiosMaterialRepository<T> repository;

    protected AbstractBiosMaterialStore(BiosMaterialRepository<T> repository) {
        this.repository = repository;
    }

    /** 올린 한 건을 이 종류의 새 행으로 만든다. */
    protected abstract T newUpload(BoardBIOS bios, BiosMaterialUpload upload);

    @Override
    public Optional<BiosMaterialOrigin> existingOrigin(Long boardBiosId) {
        return repository.findByBoardBios_Id(boardBiosId).map(BiosMaterialRow::getOrigin);
    }

    /** BMC 에서 받은 한 건을 이 종류의 새 행으로 만든다. */
    protected abstract T newCapture(BoardBIOS bios, BiosMaterialCapture capture);

    @Override
    public void putUpload(BoardBIOS bios, BiosMaterialUpload upload) {
        replace(bios, newUpload(bios, upload));
    }

    @Override
    public void putCapture(BoardBIOS bios, BiosMaterialCapture capture) {
        replace(bios, newCapture(bios, capture));
    }

    private void replace(BoardBIOS bios, T fresh) {
        repository.findByBoardBios_Id(bios.getId()).ifPresent(old -> {
            repository.delete(old);
            repository.flush();   // 펌웨어마다 한 행(UNIQUE)이라 새 행을 넣기 전에 지운 것을 반영한다
        });
        repository.save(fresh);
    }

    @Override
    public void delete(Long boardBiosId) {
        repository.delete(repository.findByBoardBios_Id(boardBiosId).orElseThrow(BiosMaterialNotFoundException::new));
    }
}
