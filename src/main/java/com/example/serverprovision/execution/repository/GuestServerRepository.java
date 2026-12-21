package com.example.serverprovision.execution.repository;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.vo.GuestToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GuestServerRepository extends JpaRepository<GuestServer, UUID>,
        JpaSpecificationExecutor<GuestServer> {

    /**
     * 재부팅 멱등성 — 동일 SMBIOS UUID 의 서버가 이미 등록되어 있는지 검사.
     * PXE 클라이언트는 매 부팅마다 /boot 를 호출하므로, 중복 등록을 사전 차단한다.
     */
    boolean existsBySystemUUID(UUID systemUUID);

    /**
     * 목록 조회 — 최근 등록 순.
     */
    List<GuestServer> findAllByOrderByCreatedAtDesc();

    /**
     * 인라인 수정 — 이름(유니크) 중복 검사. 자기 자신은 제외.
     */
    boolean existsByNameAndIdNot(String name, UUID id);

    /**
     * 인라인 수정 — 사내 시리얼 번호(유니크) 중복 검사. 자기 자신은 제외. (U1 §D1: serial 이 guest_server 로 흡수됨)
     */
    boolean existsBySerialNumberAndIdNot(String serialNumber, UUID id);

    /** 재부팅 재진입 — 기존 등록 서버 조회 (E1-0b: 토큰 lazy 발급 + dispatch 입력). */
    Optional<GuestServer> findBySystemUUID(UUID systemUUID);

    /**
     * 재부팅 멱등의 활성 한정(U6 D-3) — 회수 행은 멱등 바인딩에서 제외한다. 활성 행이 없고 회수
     * 이력만 있으면 신규 등록으로 흘러 "회수 후 재시도" 가 된다.
     */
    Optional<GuestServer> findBySystemUUIDAndDecommissionedAtIsNull(UUID systemUUID);

    /** 목록 조회의 활성 한정(U6 D-4) — 회수 행은 '회수된 서버 보기' 를 켰을 때만 전체 조회로 노출한다. */
    List<GuestServer> findAllByDecommissionedAtIsNullOrderByCreatedAtDesc();

    /** 게스트 체인의 인증이 헤더 토큰으로 서버를 찾는다. 회수된 행도 돌려주므로 회수 여부는 부르는 쪽이 본다. */
    Optional<GuestServer> findByGuestToken(GuestToken guestToken);
}
