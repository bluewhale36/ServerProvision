package com.example.serverprovision.provisioning.biossetting.repository;

import com.example.serverprovision.provisioning.biossetting.entity.BiosMaterialRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** BIOS 자료 두 종류(속성 JSON, 메뉴 XML)가 함께 쓰는 조회. 키는 BIOS 펌웨어다. */
@NoRepositoryBean
public interface BiosMaterialRepository<T extends BiosMaterialRow> extends JpaRepository<T, Long> {

    Optional<T> findByBoardBios_Id(Long boardBiosId);

    boolean existsByBoardBios_Id(Long boardBiosId);

    /** 본문을 읽지 않는 요약 조회. 종류마다 든 수치가 달라 projection 을 받는다. */
    <P extends BiosMaterialSummary> List<P> findByBoardBios_IdIn(Collection<Long> boardBiosIds, Class<P> projection);
}
