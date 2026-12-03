package com.example.serverprovision.provisioning.biossetting.repository;

import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BiosSettingTemplateRepository extends JpaRepository<BiosSettingTemplate, Long> {

    /** 목록 화면. 행마다 메인보드와 기준 펌웨어를 따로 읽지 않도록 함께 읽는다. */
    @Override
    @EntityGraph(attributePaths = {"boardModel", "baseBios"})
    List<BiosSettingTemplate> findAll(Sort sort);

    /** 메인보드 영구 삭제 판정(HF26) — 그 보드의 BIOS 세팅 템플릿 수. */
    long countByBoardModel_Id(Long boardModelId);

    /** BIOS 펌웨어 영구 삭제 판정. 그 펌웨어를 기준으로 삼은 템플릿 수. */
    long countByBaseBios_Id(Long biosId);

    /** BIOS 펌웨어 영구 삭제 판정. 그 펌웨어를 호환으로 둔 템플릿 수. 기준은 호환에 들지 않으므로 위 수와 겹치지 않는다. */
    long countByCompatibleFirmwares_Id(Long biosId);

    boolean existsByName(String name);

    /** PUT 명칭 중복 검사 — 자기 자신은 제외. */
    boolean existsByNameAndIdNot(String name, Long id);
}
