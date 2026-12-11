package com.example.serverprovision.provisioning.biossetting.enums;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * BIOS 자료 한 벌을 어디서 얻었는가. BMC 에서 받은 것은 그 펌웨어의 정본이라 올린 파일로 바꾸지 못한다.
 * 올린 것과 배포 때 넘긴 것은 바꿀 수 있다. 교체 판정과 배지 문구가 이 상수에 있다.
 */
public enum BiosMaterialOrigin {

    CAPTURED("채집") {
        @Override
        public boolean replaceableBy(BiosMaterialOrigin incoming) {
            return false;
        }

        @Override
        public String badge(LocalDateTime at, String sourceBmcIp) {
            String when = DATE.format(at) + " 채집";
            return sourceBmcIp == null ? when : when + ", " + sourceBmcIp;
        }
    },
    UPLOADED("업로드") {
        @Override
        public boolean replaceableBy(BiosMaterialOrigin incoming) {
            return true;
        }

        @Override
        public String badge(LocalDateTime at, String sourceBmcIp) {
            return DATE.format(at) + " 업로드";
        }
    },
    /** 운영 전환 때 이미 있던 자료를 그 펌웨어의 것으로 넘겼다. 그 펌웨어를 구운 직후에 받았다는 보장이 없다. */
    TRANSFERRED("이관") {
        @Override
        public boolean replaceableBy(BiosMaterialOrigin incoming) {
            return true;
        }

        @Override
        public String badge(LocalDateTime at, String sourceBmcIp) {
            return "배포 이관";
        }
    };

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final String label;

    BiosMaterialOrigin(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 이 출처의 행이 있을 때 들어오는 출처로 바꿀 수 있는가. */
    public abstract boolean replaceableBy(BiosMaterialOrigin incoming);

    /** 배지의 출처 부분(예: "2026-11-21 채집, 10.0.0.15"). */
    public abstract String badge(LocalDateTime at, String sourceBmcIp);
}
