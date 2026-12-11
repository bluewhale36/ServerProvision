package com.example.serverprovision.provisioning.biossetting.repository;

import java.util.Collection;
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

    /** 그 메인보드의 템플릿. BIOS 펌웨어 승인 창이 템플릿마다 기준과 호환을 보므로 함께 읽는다. */
    @EntityGraph(attributePaths = {"baseBios", "compatibleFirmwares"})
    List<BiosSettingTemplate> findAllByBoardModel_IdOrderByNameAsc(Long boardModelId);

    /** 고른 템플릿을 id 순으로 읽는다. 여러 템플릿을 고칠 때 행을 잡는 순서를 일정하게 한다. */
    @EntityGraph(attributePaths = {"boardModel", "baseBios", "compatibleFirmwares"})
    List<BiosSettingTemplate> findAllByIdInOrderByIdAsc(Collection<Long> ids);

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
