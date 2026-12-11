package com.example.serverprovision.execution.collection.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * BIOS 파일 관리의 펌웨어 칸에서 여는 서버 고르기 창.
 *
 * @param firmwareBlockReason 펌웨어가 수집할 수 없는 상태면 그 사유. 이때 서버 줄은 비어 있다
 * @param candidateCount      조회 조건을 걸기 전의 후보 수. 0 이면 그 메인보드에 개시 전 서버가 없다
 * @param servers             조회 조건에 맞는 서버 줄
 */
public record BiosCollectionServerPickerResponse(boolean approved, String firmwareBlockReason, long candidateCount,
                                                 List<ServerRow> servers) {

    /** 창의 서버 한 줄. 고를 수 없으면 서버의 시작 가드가 낼 첫 사유가 있다. */
    public record ServerRow(UUID id, String name, String serialNumber, String systemUuid, LocalDateTime registeredAt,
                            String blockReason) {

        public boolean selectable() {
            return blockReason == null;
        }
    }

    public boolean firmwareBlocked() {
        return firmwareBlockReason != null;
    }

    /** 조건과 상관없이 고를 후보가 하나라도 있는지. 없으면 창은 검색 줄을 두지 않는다. */
    public boolean hasCandidates() {
        return candidateCount > 0;
    }

    public List<UUID> serverIds() {
        return servers.stream().map(ServerRow::id).toList();
    }
}
