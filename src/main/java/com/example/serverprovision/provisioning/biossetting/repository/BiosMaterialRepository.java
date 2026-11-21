package com.example.serverprovision.provisioning.biossetting.repository;

import com.example.serverprovision.provisioning.biossetting.entity.BiosMaterialRow;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.List;
import java.util.Optional;

/** BIOS 자료 두 종류(레지스트리 · 메뉴 자료)가 함께 쓰는 조회(S23-2-1). 키는 (보드, BIOS 버전)이다. */
@NoRepositoryBean
public interface BiosMaterialRepository<T extends BiosMaterialRow> extends JpaRepository<T, Long> {

    Optional<T> findByBoardModel_IdAndBiosVersion(Long boardModelId, BiosVersion biosVersion);

    Optional<T> findByIdAndBoardModel_Id(Long id, Long boardModelId);

    List<BiosMaterialSummary> findByBoardModel_IdOrderByCapturedAtDesc(Long boardModelId);

    boolean existsByBoardModel_Id(Long boardModelId);
}
