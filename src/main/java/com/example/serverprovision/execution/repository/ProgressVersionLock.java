package com.example.serverprovision.execution.repository;

import com.example.serverprovision.execution.entity.ProvisioningProgress;

/**
 * 진행 기록의 내용을 바꾸지 않으면서 버전만 올리는 잠금. 진행 기록을 고치지 않는 조작(회수)이
 * 같은 때 그 기록을 읽은 굽기 워커의 착수를 버전 충돌로 멈추게 할 때 쓴다.
 */
public interface ProgressVersionLock {

    /**
     * 이미 읽어 둔 진행 기록의 버전을 이 트랜잭션이 커밋될 때 올린다.
     * 조회에 잠금 모드를 주는 방식은 쓰지 않는다. 이미 읽은 엔티티를 다시 조회하면 Hibernate 가 버전 증가를 예약하지 않는다.
     */
    void forceVersionIncrement(ProvisioningProgress progress);
}
