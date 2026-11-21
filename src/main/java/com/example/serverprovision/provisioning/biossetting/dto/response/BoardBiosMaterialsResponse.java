package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 메인보드 목록 셋째 칸의 BIOS 자료 표(S23-2-1). 보드 기본 정보는 같은 칸의 보드 응답이 든다.
 * 행 순서는 해석의 후보 순서(1위 번들, 번들 순위, 최근 시각)다.
 *
 * @param manageBlockReason 업로드 · 삭제를 막는 사유(권한). 할 수 있으면 {@code null}
 */
public record BoardBiosMaterialsResponse(
        Long boardModelId,
        String manageBlockReason,
        List<Row> rows
) {

    public boolean canManage() {
        return manageBlockReason == null;
    }

    /** 표 아래 한 줄로 두는 삭제 차단 사유(채집본이 있을 때). 칸마다 되풀이하지 않으려고 표 전체에서 하나만 꺼낸다. */
    public String deleteBlockNote() {
        return rows.stream()
                .flatMap(row -> Stream.of(row.registry(), row.setupData()))
                .filter(Objects::nonNull)
                .map(Cell::deleteBlockReason)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * BIOS 버전 한 줄.
     *
     * @param top 편집기의 목표(1위 활성 번들) 버전인가
     * @param bundleRegistered 이 버전의 BIOS 펌웨어({@code BoardBIOS})가 자원에 있는가(화면 열 "FW 등록 여부")
     */
    public record Row(String biosVersion, boolean top, boolean bundleRegistered, Cell registry, Cell setupData) {
    }

    /**
     * 자료 한 칸. 행이 없으면 칸 자체가 {@code null} 이다.
     *
     * @param source 채집본은 BMC 주소, 업로드본은 올린 사용자
     * @param sourceIsAddress {@code source} 가 BMC 주소인가(식별자 글꼴로 그린다)
     * @param deleteBlockReason 삭제를 막는 사유(채집본). 지울 수 있으면 {@code null}
     */
    public record Cell(Long id, String originLabel, String at, String source, boolean sourceIsAddress,
                       String deleteBlockReason) {

        public boolean deletable() {
            return deleteBlockReason == null;
        }
    }
}
