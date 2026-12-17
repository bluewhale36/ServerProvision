package com.example.serverprovision.provisioning.biossetting.dto.response;

import java.util.List;

/**
 * BIOS 펌웨어 목록 셋째 칸의 'BIOS 자료' 행. 펌웨어 하나의 속성 JSON 과 메뉴 XML 을 든다.
 *
 * @param uploadBlockReason 올리기를 막는 사유(권한, 승인 잠금, 채집본). 올릴 수 있으면 {@code null}
 * @param coverageLines     두 자료가 모두 있을 때의 대조 줄 목록. 승인하는 사람이 보는 판단 재료다. 두 자료를 읽지 못하면 그 사실 한 줄이고, 자료가 하나라도 없으면 빈 목록이다
 */
public record BiosMaterialsResponse(
        Long boardBiosId,
        Cell registry,
        Cell setupData,
        String uploadBlockReason,
        List<String> coverageLines
) {

    public boolean canUpload() {
        return uploadBlockReason == null;
    }

    /**
     * 자료 한 칸. 행이 없으면 칸 자체가 {@code null} 이다.
     *
     * @param kindPath          지우기 주소의 종류 조각
     * @param badge             출처와 받은 때(예: "2026-11-30 업로드")
     * @param source            채집본은 BMC 주소, 손으로 올린 것은 올린 사용자. 넘긴 자료는 받았던 BMC 주소가 있으면 그것
     * @param sourceIsAddress   {@code source} 가 BMC 주소인가(식별자 글꼴로 그린다)
     * @param countLabel        파일에 든 항목 수(예: "속성 4321개", "페이지 798개")
     * @param deletable         지울 수 있는가. 막는 사유(등급, 승인 잠금)는 올리기 버튼이 한 번만 보인다
     */
    public record Cell(String kindPath, String badge, String source, boolean sourceIsAddress, String countLabel,
                       boolean deletable) {
    }
}
