package com.example.serverprovision.execution.engine.rhel;

import com.example.serverprovision.execution.engine.ProvisioningHistoryRecorder;
import com.example.serverprovision.execution.engine.osinstall.LinuxInstallLedger;
import com.example.serverprovision.execution.engine.osinstall.OsInstallOrigin;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * RHEL 설치 원장(E4-1-b-4-2). 서빙 행을 열고 첫 부팅 완료 보고로 닫는 규칙은 Ubuntu 와 같은 {@link LinuxInstallLedger} 다
 * (E4-1-c-4 · c-5 에서 올림). meta 에 kickstart · 해시 · 토큰은 없다.
 */
@Component
public class RhelInstallLedger extends LinuxInstallLedger {

    public RhelInstallLedger(ProvisioningHistoryRecorder recorder, ProvisioningHistoryRepository historyRepository,
                             ObjectMapper objectMapper) {
        super(recorder, historyRepository, objectMapper);
    }

    @Override
    public OsInstallOrigin origin() {
        return OsInstallOrigin.RHEL_INSTALL;
    }
}
