package com.example.serverprovision.management.bios;

import com.example.serverprovision.management.bios.entity.BoardBIOS;

import java.util.List;
import java.util.Optional;

/**
 * "이 보드의 굽기 목표 BIOS" 를 정하는 술어 하나. 순위 순 목록에서 휴지통이 아니고 활성이고 승인된 첫 펌웨어다.
 * 자원 목록의 최신 표시({@code BiosService}), 굽기 목표 해석({@code FirmwareResolver}), BIOS 자료 해석
 * ({@code BiosRegistryResolver})이 모두 이 메서드를 부르므로 화면이 보여 주는 것과 실행이 고르는 것이 어긋나지 않는다.
 */
public final class BoardBiosCatalog {

    private BoardBiosCatalog() {
    }

    public static Optional<BoardBIOS> latestUsable(List<BoardBIOS> rankOrdered) {
        return rankOrdered.stream()
                .filter(BoardBIOS::isUsable)
                .findFirst();
    }

    /** 그 펌웨어를 승인한 뒤의 굽기 목표. 승인하기 전에 미리 본다. */
    public static Optional<BoardBIOS> latestUsableOnceApproved(List<BoardBIOS> rankOrdered, BoardBIOS candidate) {
        return rankOrdered.stream()
                .filter(bios -> bios.isUsable() || (isSame(bios, candidate) && bios.isUsableOnceApproved()))
                .findFirst();
    }

    /** 그 펌웨어의 승인을 취소한 뒤의 굽기 목표. 남는 것이 없으면 빈 값이다. */
    public static Optional<BoardBIOS> latestUsableWithout(List<BoardBIOS> rankOrdered, BoardBIOS revoked) {
        return rankOrdered.stream()
                .filter(bios -> !isSame(bios, revoked))
                .filter(BoardBIOS::isUsable)
                .findFirst();
    }

    private static boolean isSame(BoardBIOS one, BoardBIOS other) {
        return one.getId().equals(other.getId());
    }
}
