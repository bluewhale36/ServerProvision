package com.example.serverprovision.provisioning.biossetting.enums;

import java.util.List;

/**
 * 템플릿의 값이 어느 BIOS 펌웨어의 속성 JSON 과 어긋나는 방식. 문장은 상수가 만들고 화면, 차단 사유, 원장이 같은 문장을 쓴다.
 * 화면이 항목 이름을 따로 그릴 때는 이름을 뺀 {@link #detail} 만 쓴다.
 */
public enum BiosStaleKind {

    /** 속성 JSON 에 그 속성이 없다. */
    MISSING_ATTRIBUTE {
        @Override
        public String detail(String storedRaw, List<String> allowed) {
            return "이 BIOS 에 없는 항목";
        }
    },
    /** 속성은 있으나 그 BIOS 에서는 읽기 전용이라 값을 넣을 수 없다. */
    READ_ONLY {
        @Override
        public String detail(String storedRaw, List<String> allowed) {
            return "이 BIOS 에서 바꿀 수 없는 항목";
        }
    },
    /** 속성은 있으나 값이 허용 값이 아니다. */
    VALUE_NOT_ALLOWED {
        @Override
        public String detail(String storedRaw, List<String> allowed) {
            return storedRaw + "(허용 값: " + String.join(", ", allowed) + ")";
        }

        @Override
        public String message(String attributeName, String storedRaw, List<String> allowed) {
            return attributeName + " = " + detail(storedRaw, allowed);
        }
    };

    /** 항목 이름을 뺀 사유. 화면이 항목의 화면 이름 곁에 둔다. */
    public abstract String detail(String storedRaw, List<String> allowed);

    /** 속성 이름을 넣은 한 문장. 할당 차단 사유와 원장이 쓴다. */
    public String message(String attributeName, String storedRaw, List<String> allowed) {
        return attributeName + "(" + detail(storedRaw, allowed) + ")";
    }
}
