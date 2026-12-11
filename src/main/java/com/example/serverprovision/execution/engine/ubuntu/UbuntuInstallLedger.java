package com.example.serverprovision.execution.engine.ubuntu;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.osinstall.LinuxInstallLedger;
import com.example.serverprovision.execution.engine.osinstall.OsInstallOrigin;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Ubuntu 설치 원장(E4-1-c-4). 서빙 행을 열고 첫 부팅 완료 보고로 닫는 규칙은 RHEL 과 같은 {@link LinuxInstallLedger} 다. */
@Component
public class UbuntuInstallLedger extends LinuxInstallLedger {

    public UbuntuInstallLedger(ProvisioningHistoryRecorder recorder, ProvisioningHistoryRepository historyRepository,
                               ObjectMapper objectMapper) {
        super(recorder, historyRepository, objectMapper);
    }

    @Override
    public OsInstallOrigin origin() {
        return OsInstallOrigin.UBUNTU_INSTALL;
    }
}
