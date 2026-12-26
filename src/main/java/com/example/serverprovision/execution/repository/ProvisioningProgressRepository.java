package com.example.serverprovision.execution.repository;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProvisioningProgressRepository extends JpaRepository<ProvisioningProgress, UUID>, ProgressVersionLock {

    Optional<ProvisioningProgress> findByGuestServer_Id(UUID guestServerId);

    List<ProvisioningProgress> findAllByGuestServer_IdIn(List<UUID> guestServerIds);

    /**
     * 워커의 대상. 커서가 이 step 들 중 하나에 있고 실패, 종단, 회수되지 않은 서버다. 굽기, 설정, 설치 시한 워커가 함께 쓴다.
     * 회수한 서버를 여기서 거르지 않으면 워커마다 따로 걸러야 하고, 빠뜨린 워커가 넘겨준 장비에 명령을 보낸다(HF71).
     */
    @Query("""
            select p from ProvisioningProgress p
            where p.currentStep in :steps and p.failedAt is null and p.completedAt is null
              and p.guestServer.decommissionedAt is null""")
    List<ProvisioningProgress> findAllRunningAt(@Param("steps") Collection<ProvisioningPhaseStep> steps);
}
