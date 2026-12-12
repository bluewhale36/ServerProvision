package com.example.serverprovision.execution.collection.spi;

import com.example.serverprovision.execution.vo.IpAddressVO;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 수집이 BMC 에서 받은 자료 둘을 그 펌웨어의 자료로 저장하는 창구. 수집이 자료의 저장 방식을 알지 않게 둔다.
 * 구현은 둘을 실제 파서로 읽어 본 뒤 한 번에 바꾼다. 승인된 펌웨어는 받은 속성 JSON 이 지금 것과 같을 때만 바꾼다.
 */
public interface BiosCollectionMaterialPort {

    /** 결과를 값으로 돌려준다. 예외로 알리지 않는다(수집 주기의 트랜잭션을 깨지 않기 위해서다). */
    StoreResult store(Long biosId, CollectedMaterials materials);

    /** 저장의 결과 셋. */
    sealed interface StoreResult permits Stored, NeedsReview, Rejected {
    }

    /** 두 자료를 바꿨다. */
    record Stored() implements StoreResult {
    }

    /** 승인된 자료와 달라 바꾸지 않았다. {@code difference} 는 무엇이 다른지의 요약이다. */
    record NeedsReview(String difference) implements StoreResult {
    }

    /** 저장할 수 없어 바꾸지 않았다. {@code reason} 은 그 까닭이다. */
    record Rejected(String reason) implements StoreResult {
    }

    /** BMC 에서 받은 자료 둘과 받은 때의 사실. 메뉴 XML 은 풀린 원본 바이트다. */
    record CollectedMaterials(String registryJson, byte[] setupData, LocalDateTime capturedAt,
                              IpAddressVO bmcIp, UUID guestServerId) {
    }
}
