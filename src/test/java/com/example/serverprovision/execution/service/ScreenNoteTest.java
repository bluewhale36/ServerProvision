package com.example.serverprovision.execution.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ScreenNoteTest {

    @Test
    @DisplayName("요청 경로를 빼고 항목 상수를 항목 이름으로 바꾼다 — 원장 원문은 그대로 둔다")
    void cleans() {
        assertThat(ScreenNote.of("POST /api/session — 자격증명 거부(CSRFToken 없음)")).isEqualTo("자격증명 거부(CSRFToken 미수신)");
        assertThat(ScreenNote.of("DATE_TIME — PUT /api/settings/date-time — BMC 가 데이터를 거절했습니다(invalid, code 1)"))
                .isEqualTo("시간 설정: BMC 가 데이터를 거절했습니다(invalid, code 1)");
        assertThat(ScreenNote.of(null)).isNull();
    }

    @Test
    @DisplayName("HF56 OS 설치 행의 출처 표지(rhel-install · ubuntu-install · windows-install) 하나뿐인 사유는 null 이라 화면이 '-' 를 보인다")
    void osInstallOriginIsHidden() {
        assertThat(ScreenNote.of("rhel-install")).isNull();
        assertThat(ScreenNote.of("ubuntu-install")).isNull();
        assertThat(ScreenNote.of("windows-install")).isNull();
        assertThat(ScreenNote.of("rhel-install 실패")).isNotNull();
    }

    @Test
    @DisplayName("HF63 OS 설정 원장의 출처 표지(rhel-first-boot) 하나뿐인 사유도 null 이다(스크립트 · 실패 없는 완료 행)")
    void osSettingOriginIsHidden() {
        assertThat(ScreenNote.of("rhel-first-boot")).isNull();
        assertThat(ScreenNote.of("rhel-first-boot 판정 실패")).isNotNull();
    }

    @Test
    @DisplayName("HF63 신원 불일치 원문(마침표 없음, 계정 표준화의 대시 줄)을 디자인 판정 문장으로 바꾼다. 다른 문장에 든 같은 글귀는 그대로")
    void identityMismatchSentences() {
        assertThat(ScreenNote.of("응답한 장비의 보드 시리얼이 이 서버와 다릅니다"))
                .isEqualTo("응답한 장비의 보드 시리얼이 이 서버와 다릅니다.");
        assertThat(ScreenNote.of("응답한 장비의 보드 시리얼이 이 서버와 다릅니다 — 계정 변경을 중단했습니다"))
                .isEqualTo("응답한 장비의 보드 시리얼이 이 서버와 다릅니다. BMC 계정을 바꾸지 않았습니다.");
        assertThat(ScreenNote.of("응답한 장비의 보드 시리얼이 이 서버와 다릅니다."))
                .isEqualTo("응답한 장비의 보드 시리얼이 이 서버와 다릅니다.");
    }

    @Test
    @DisplayName("저장된 엔진 · 에이전트 문장(옛 문장 포함)을 사람 말로 바꾼다")
    void rewritesStoredSentences() {
        assertThat(ScreenNote.of("no raid-class pci device")).isEqualTo("RAID 카드(PCI)를 찾지 못했습니다");
        // 복귀 시한 실패의 옛 문장은 재시도 전에 확인할 것을 말하는 지금 문장으로 보인다(HF48-2)
        assertThat(ScreenNote.of("전원을 넣은 뒤 시한 안에 돌아오지 않았습니다"))
                .isEqualTo("전원을 켠 뒤 시한 안에 서버가 돌아오지 않았습니다. 부팅 순서에서 PXE 부팅이 디스크보다 앞서는지 확인해야 합니다.");
        assertThat(ScreenNote.of("no family driver bound (server hint: mpt3sas megaraid_sas)"))
                .isEqualTo("RAID 카드 드라이버가 올라오지 않았습니다(기대한 드라이버: mpt3sas megaraid_sas)");
        assertThat(ScreenNote.of("다음 부팅 PXE 강제 : 반영 확인 · 재시작(ForceRestart) 발행 — 게스트가 PXE 로 돌아오면 이어서 진행합니다."))
                .isEqualTo("재시작 명령을 보냈습니다.");
        assertThat(ScreenNote.of("다음 부팅 PXE 강제 : 반영 확인 · 전원이 켜졌습니다 (Reset(On) → PowerState 폴링 확인)."))
                .isEqualTo("전원을 켰습니다.");
        assertThat(ScreenNote.of("전송 완료")).isEqualTo("굽기 완료");
        assertThat(ScreenNote.of("목표 F29 · 확인 F27")).isEqualTo("구운 뒤 다시 읽은 버전이 목표와 다릅니다(목표 F29, 읽은 값 F27).");
        assertThat(ScreenNote.of("재진입 6회 — 상한 5회 초과")).isEqualTo("재부팅이 상한(5회)을 넘겨 반복됐습니다");
        assertThat(ScreenNote.of("hold-ttl")).isEqualTo("자원 대기 시한이 지나 실패했습니다. 자원을 되살린 뒤 재시도해야 합니다.");
        assertThat(ScreenNote.of("BIOS F45 레지스트리 허용값 밖 : PCIS007 = Disabled — 허용 {Enabled}"))
                .isEqualTo("BIOS 설정 템플릿이 이 보드의 BIOS(F45)와 맞지 않습니다: PCIS007 = Disabled(허용 값: Enabled)");
    }

    @Test
    @DisplayName("RAID 진단 보고를 해석하지 못한 사유에서 해석기의 예외 원문을 화면에 내지 않는다")
    void hidesTheParserExceptionOfAnUnparsableRaidReport() {
        String raw = "RAID 인벤토리 보고 해석 실패 : Unrecognized token 'Controller': was expecting (JSON String, Number)\n"
                + " at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); byte offset: #UNKNOWN]";

        // RAID 구성 단계의 실패 사유
        assertThat(ScreenNote.of(raw)).isEqualTo("RAID 정보를 해석하지 못했습니다.");
        // 진단 수집의 생략 목록. 그 항목만 줄이고 뒤의 항목은 남긴다(항목 사이의 가운뎃점은 화면에서 쉼표가 된다).
        assertThat(ScreenNote.of("raid(unparsable)=" + raw)).isEqualTo("RAID 정보를 해석하지 못했습니다");
        assertThat(ScreenNote.of("raid(unparsable)=" + raw + " · raid(TOOL_MISSING)=storcli64/storcli not found"))
                .isEqualTo("RAID 정보를 해석하지 못했습니다, RAID 정보를 모으지 못했습니다: 진단 이미지에 RAID 관리 도구(storcli)가 없습니다");
        // 해석기가 사람 말로 적은 사유는 종전대로 보인다.
        assertThat(ScreenNote.of("raid(unparsable)=진단 보고에 PCI 장치 목록이 없습니다"))
                .isEqualTo("RAID 정보를 해석하지 못했습니다: 진단 보고에 PCI 장치 목록이 없습니다");
        assertThat(ScreenNote.of("진단 보고에 PCI 장치 목록이 없습니다")).isEqualTo("진단 보고에 PCI 장치 목록이 없습니다");
    }


    @Test
    @DisplayName("HF48-3 원장에 새로 적는 원인 문장과 사건 문장은 화면 변환을 거쳐도 그대로다")
    void newLedgerSentencesPassThroughUnchanged() {
        for (com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason reason
                : com.example.serverprovision.execution.engine.firmware.FirmwareAxisReason.values()) {
            assertThat(ScreenNote.of(reason.getCause())).as(reason.name()).isEqualTo(reason.getCause());
        }
        for (String sentence : java.util.List.of(
                "BMC: 펌웨어 파일의 무결성 표식이 없습니다.",
                "BIOS: 펌웨어 파일이 변조됐거나 손상됐습니다. BMC: 펌웨어 파일의 무결성 표식이 없습니다.",
                "자원이 갖춰져 다시 진행합니다.",
                "운영자가 재시도했습니다.",
                "읽은 버전이 목표 버전과 같습니다(BIOS F29, BMC 13.06.27).",
                "구운 펌웨어가 없어 확인할 것이 없습니다.",
                "BMC 에 닿지 못해 다시 시도합니다.",
                "BMC 를 구운 뒤 재기동하는 중이라 닿지 않습니다. 다시 시도합니다.",
                "BMC 에 다시 닿았습니다.",
                "구울 펌웨어가 정해지지 않았습니다.")) {
            assertThat(ScreenNote.of(sentence)).isEqualTo(sentence);
        }
    }
}
