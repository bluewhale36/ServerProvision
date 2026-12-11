package com.example.serverprovision.execution.collection.repository;

import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionOutcome;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BiosCollectionRepository extends JpaRepository<BiosCollection, Long> {

    /** 실행기가 집을 진행 중인 수집의 id. */
    @Query("select c.id from BiosCollection c where c.outcome = :outcome order by c.id")
    List<Long> findIdsByOutcome(BiosCollectionOutcome outcome);

    /** 그 서버의 가장 최근 수집. 잠금과 화면 표시가 이 한 건을 본다. */
    Optional<BiosCollection> findFirstByGuestServer_IdOrderByIdDesc(UUID guestServerId);

    Optional<BiosCollection> findByActiveBiosId(Long biosId);

    /** 다른 서버의 수집을 가리키는 요청을 가려내려고 서버 id 와 함께 찾는다. */
    Optional<BiosCollection> findByIdAndGuestServer_Id(Long id, UUID guestServerId);

    /** 서버 여럿의 진행 중인 수집. 목록의 표지 재료다. */
    @Query("select c.activeServerId from BiosCollection c where c.activeServerId in :serverIds")
    List<UUID> findActiveServerIdsIn(List<UUID> serverIds);

    /** 펌웨어마다 진행 중인 수집. 한 펌웨어에 진행 중인 수집은 하나뿐이다(유일 색인). */
    @Query("select c from BiosCollection c join fetch c.guestServer where c.activeBiosId in :biosIds")
    List<BiosCollection> findActiveByBiosIdIn(Collection<Long> biosIds);

    /** 펌웨어마다 가장 최근에 닫힌 수집. 재시도는 예전 수집을 다시 열어 닫으므로 연 순서가 아니라 닫힌 시각으로 고른다. */
    @Query("select c from BiosCollection c join fetch c.guestServer where c.bios.id in :biosIds and c.finishedAt = "
            + "(select max(l.finishedAt) from BiosCollection l where l.bios.id = c.bios.id)")
    List<BiosCollection> findLastClosedByBiosIdIn(Collection<Long> biosIds);

    /** 그 메인보드의 펌웨어 가운데 진행 중인 수집이 있는가. */
    @Query("select count(c) > 0 from BiosCollection c where c.activeBiosId is not null and c.bios.boardModel.id = :boardModelId")
    boolean existsActiveOnBoard(Long boardModelId);
}
