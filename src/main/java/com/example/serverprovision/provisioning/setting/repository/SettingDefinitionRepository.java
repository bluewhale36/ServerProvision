package com.example.serverprovision.provisioning.setting.repository;

import java.util.Collection;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SettingDefinitionRepository extends JpaRepository<SettingDefinition, Long>,
        JpaSpecificationExecutor<SettingDefinition> {

    /** create 명칭 중복 검사 — <b>활성</b> 정의서만 대상(U3-2-b DEC-B, soft-delete 이름은 재사용 허용). */
    boolean existsByNameAndIsDeletedFalse(String name);

    /** update 명칭 중복 검사 — 자기 자신 제외 + 활성 전용(DEC-B). */
    boolean existsByNameAndIdNotAndIsDeletedFalse(String name, Long id);

    /** 수정 대상 조회 — soft-deleted 정의서는 편집 불가라 활성만 찾는다(없으면 404). */
    Optional<SettingDefinition> findByIdAndIsDeletedFalse(Long id);

    /** purge 대상 조회 — soft-delete 선행 강제(DEC-E). 활성/부재는 빈 Optional → 404. */
    Optional<SettingDefinition> findByIdAndIsDeletedTrue(Long id);

    /** 할당 선택지({@code findAssignable}) — 활성 전용(DEC-F). 목록 화면은 S8-1 부터 {@code SettingSpecifications} 로 조회한다. */
    List<SettingDefinition> findAllByIsDeletedFalseOrderByIdAsc();

    /** 활성(삭제 안 된) 정의서를 주어진 정렬로 — 할당 선택지(U9 CP7, 최근 생성 순). */
    List<SettingDefinition> findAllByIsDeletedFalse(org.springframework.data.domain.Sort sort);

    /** 그 BIOS 세팅 템플릿을 고른 정의서(휴지통 포함). 살아 있는 것이 먼저이고 그 안에서는 만든 순서다. */
    @Query("select d from SettingDefinition d where d.id in "
            + "(select owner.id from SettingDefinition owner join owner.processes p join p.templateRefs ref where ref = :templateId) "
            + "order by d.isDeleted asc, d.id asc")
    List<SettingDefinition> findAllReferencingTemplate(@Param("templateId") Long templateId);

    /** 템플릿마다 그것을 고른 세팅 정의서 수(휴지통 제외). 결과의 한 행은 [템플릿 id, 정의서 수] 다. 쓰는 정의서가 없는 템플릿은 행이 없다. */
    @Query("select ref, count(distinct d.id) from SettingDefinition d join d.processes p join p.templateRefs ref "
            + "where d.isDeleted = false and ref in :templateIds group by ref")
    List<Object[]> countDefinitionsReferencingTemplates(@Param("templateIds") Collection<Long> templateIds);

    /** 템플릿을 고른 세팅 정의서의 짝(휴지통 제외). 결과의 한 행은 [정의서 id, 템플릿 id] 다. 같은 정의서 안의 템플릿끼리 볼 때 쓴다(U10). */
    @Query("select distinct d.id, ref from SettingDefinition d join d.processes p join p.templateRefs ref "
            + "where d.isDeleted = false and ref in :templateIds")
    List<Object[]> findDefinitionTemplatePairs(@Param("templateIds") Collection<Long> templateIds);
}
