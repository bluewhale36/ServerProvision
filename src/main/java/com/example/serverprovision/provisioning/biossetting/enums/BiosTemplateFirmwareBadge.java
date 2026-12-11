package com.example.serverprovision.provisioning.biossetting.enums;

import com.example.serverprovision.management.bios.entity.BoardBIOS;

/**
 * 템플릿 화면이 BIOS 펌웨어 버전 곁에 붙이는 표지. 문구와 색은 자원 관리 화면의 상태 어휘를 따른다.
 * 기준 펌웨어 선택 화면, 편집 화면의 호환 펌웨어 표, 상세와 목록이 같은 표지를 쓴다. 붙일지는 상수가 판정한다.
 */
public enum BiosTemplateFirmwareBadge {

    /** 그 메인보드의 굽기 목표. BIOS 파일 관리 화면의 '최신' 표시와 같은 펌웨어다. */
    LATEST("최신", "n-badge-blue") {
        @Override
        public boolean appliesTo(BoardBIOS firmware, boolean flashTarget) {
            return flashTarget;
        }
    },
    UNVERIFIED("미검증", "n-badge-gray") {
        @Override
        public boolean appliesTo(BoardBIOS firmware, boolean flashTarget) {
            return !firmware.isDeleted() && !firmware.isApproved();
        }
    },
    DISABLED("비활성", "n-badge-off") {
        @Override
        public boolean appliesTo(BoardBIOS firmware, boolean flashTarget) {
            return !firmware.isDeleted() && !firmware.isEnabled();
        }
    },
    DEPRECATED("사용 중단", "n-badge-yellow") {
        @Override
        public boolean appliesTo(BoardBIOS firmware, boolean flashTarget) {
            return !firmware.isDeleted() && firmware.isDeprecated();
        }
    },
    /** 휴지통의 펌웨어는 다른 상태 표지 없이 이것만 붙인다. */
    DELETED("삭제", "n-badge-gray") {
        @Override
        public boolean appliesTo(BoardBIOS firmware, boolean flashTarget) {
            return firmware.isDeleted();
        }
    };

    private final String label;
    private final String cssClass;

    BiosTemplateFirmwareBadge(String label, String cssClass) {
        this.label = label;
        this.cssClass = cssClass;
    }

    /**
     * @param flashTarget 그 펌웨어가 메인보드의 굽기 목표인가
     */
    public abstract boolean appliesTo(BoardBIOS firmware, boolean flashTarget);

    public String label() {
        return label;
    }

    public String cssClass() {
        return cssClass;
    }
}
