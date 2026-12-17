package com.example.serverprovision.execution.repository;

import com.example.serverprovision.execution.entity.ProvisioningProgress;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

/** {@link ProgressVersionLock} 의 구현. Spring Data 가 이름(Impl)으로 찾아 저장소에 끼운다. */
class ProgressVersionLockImpl implements ProgressVersionLock {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void forceVersionIncrement(ProvisioningProgress progress) {
        entityManager.lock(progress, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
    }
}
