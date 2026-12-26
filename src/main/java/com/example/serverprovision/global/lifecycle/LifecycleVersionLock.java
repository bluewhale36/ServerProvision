package com.example.serverprovision.global.lifecycle;

import com.example.serverprovision.global.entity.LifecycleEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

/**
 * 자원 파일을 건드리기 전에 그 자원의 행을 먼저 차지한다. 파일을 옮긴 뒤 커밋에서 잠금 충돌이 드러나면
 * 파일은 옮겨졌고 DB 만 되돌아간다. 그래서 충돌을 파일 조작 앞에서 드러낸다.
 */
@Repository
public class LifecycleVersionLock {

	@PersistenceContext
	private EntityManager entityManager;

	/**
	 * 그 행을 잠그면서 잠금 값이 읽은 때와 같은지 본다. 읽은 뒤 다른 요청이 그 행을 고쳤으면 여기서 충돌로 끝난다.
	 * 잠근 뒤에는 이 트랜잭션이 행을 쥐고 있어 커밋까지 다른 요청이 끼어들지 못한다.
	 *
	 * <p>잠금 값을 올리는 UPDATE 로 차지하지 않는다. JDBC 묶음 전송(hibernate.jdbc.batch_size)이 켜져 있으면
	 * 그 UPDATE 가 묶음에 남아 커밋 때 나가고, 충돌이 파일을 옮긴 뒤에야 드러난다. 조회는 묶이지 않는다.</p>
	 */
	public void claimBeforeFileChange(LifecycleEntity entity) {
		entityManager.lock(entity, LockModeType.PESSIMISTIC_WRITE);
	}
}
