package com.example.serverprovision.execution.engine.ubuntu.autoinstall;

import com.example.serverprovision.execution.engine.osinstall.InstallDisk;
import com.example.serverprovision.execution.engine.osinstall.firstboot.FirstBootReport;

import java.util.Objects;

/**
 * 실행 때만 아는 autoinstall 재료(E4-1-c-3). 디스크는 필수다. 디스크 없이 storage 를 내면 설치 프로그램이 다른 디스크를 지울 수 있다.
 *
 * @param mirrorUrl  패키지 미러(apt primary, 환경 변수 {@code UBUNTU_INSTALL_MIRROR_URL})
 * @param instanceId     cloud-init meta-data 의 instance-id. 같은 서버를 다시 설치해도 새 값이어야 cloud-init 이 설정을 다시 읽는다
 * @param report         첫 부팅 완료 보고 재료(E4-1-c-5, RHEL 과 같은 유닛)
 * @param errorReportUrl 설치 프로그램 오류 보고 주소(E4-1-c-5, error-commands)
 */
public record AutoinstallRuntime(InstallDisk disk, String mirrorUrl, String instanceId, FirstBootReport report,
                                 String errorReportUrl) {

    public AutoinstallRuntime {
        Objects.requireNonNull(disk, "disk");
        Objects.requireNonNull(mirrorUrl, "mirrorUrl");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(errorReportUrl, "errorReportUrl");
    }
}
