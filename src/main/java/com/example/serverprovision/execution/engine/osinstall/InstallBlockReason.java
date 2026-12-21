package com.example.serverprovision.execution.engine.osinstall;

/** 정의서를 설치 설정(kickstart · autoinstall)으로 옮길 수 없는 사유. 환경 · 패키지 그룹은 RHEL 만 쓴다. 문구는 화면에 나가므로 DESIGN.md 7절 문체를 따른다. */
public enum InstallBlockReason {

    OS_METADATA_MISSING {
        @Override
        public String message(String detail) {
            return "정의서의 설치 OS(id " + detail + ")를 찾을 수 없습니다.";
        }
    },
    UNSUPPORTED_RELEASE {
        @Override
        public String message(String detail) {
            return detail + " 는 설치를 지원하는 OS 로 등록되지 않았습니다. 지원하는 OS 버전 아래에 등록한 ISO 를 정의서에서 골라야 합니다.";
        }
    },
    ISO_NOT_SELECTED {
        @Override
        public String message(String detail) {
            return "정의서에 설치 ISO 가 지정되지 않았습니다. 정의서에서 ISO 를 골라야 합니다.";
        }
    },
    ENVIRONMENT_MISSING {
        @Override
        public String message(String detail) {
            return "설치 환경(id " + detail + ")을 카탈로그에서 찾을 수 없습니다.";
        }
    },
    PACKAGE_GROUP_MISSING {
        @Override
        public String message(String detail) {
            return "추가 패키지 그룹(id " + detail + ")을 카탈로그에서 찾을 수 없습니다.";
        }
    },
    /** HF54 전에 저장한 정의서의 할당. 저장은 이제 막히므로 옛 할당에서만 난다. detail = 사용자 이름. */
    USER_PASSWORD_MISSING {
        @Override
        public String message(String detail) {
            return "정의서에 사용자(" + detail + ")의 비밀번호가 없습니다. 정의서에서 비밀번호를 입력한 뒤 다시 할당해야 합니다.";
        }
    },
    /** HF54 전에 저장한 Ubuntu 정의서의 할당. detail = 첫 사용자 이름. */
    FIRST_USER_NOT_SUDO {
        @Override
        public String message(String detail) {
            return "정의서의 첫 사용자(" + detail + ")는 sudo 권한이 없습니다. Ubuntu 설치는 첫 사용자에게 sudo 권한이 있어야 합니다. "
                    + "정의서를 고친 뒤 다시 할당해야 합니다.";
        }
    };

    public abstract String message(String detail);
}
