package com.example.serverprovision.execution.engine.firmware;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 그 서버의 펌웨어를 구울 수단을 고른다. 굽기 워커와 서버 상세 화면이 함께 부른다.
 * 수단이 없는 서버를 워커는 지나치는데, 화면이 그 판정을 따로 하면 워커가 하지 않는 일을 하는 중이라고 말하게 된다.
 */
@Component
@RequiredArgsConstructor
public class FirmwareUpdateProviders {

    private final List<FirmwareUpdateProvider> providers;

    public Optional<FirmwareUpdateProvider> forServer(GuestServer server, GuestServerDetail detail) {
        return providers.stream().filter(candidate -> candidate.supports(server, detail)).findFirst();
    }
}
