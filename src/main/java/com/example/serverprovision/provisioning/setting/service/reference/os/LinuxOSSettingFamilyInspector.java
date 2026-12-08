package com.example.serverprovision.provisioning.setting.service.reference.os;

import com.example.serverprovision.provisioning.setting.dto.request.LinuxOSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.OSSettingRequest;
import com.example.serverprovision.provisioning.setting.dto.request.ServiceDirectiveRequest;
import com.example.serverprovision.provisioning.setting.exception.InvalidServiceDirectiveException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 리눅스 계열 OS 설정 참조 검사의 공통부(E4-1-c-6). 서비스 · 패키지 · 스크립트 · SELinux 는 값이지 자원 참조가 아니라 계열 고유 참조가
 * 없고, 형식과 개수 상한은 Layer A 가 맡는다. 여기서는 목록 사이의 규칙(같은 서비스에 지시 둘)만 본다. 계열마다 이 클래스를 상속한
 * 빈 하나를 두고, 고유 규칙이 생기면 그 빈에서 자란다.
 */
public abstract class LinuxOSSettingFamilyInspector implements OSSettingFamilyInspector {

    @Override
    public void validateReferences(OSSettingRequest request) {
        Set<String> seen = new HashSet<>();
        for (ServiceDirectiveRequest service : ((LinuxOSSettingRequest) request).getServices()) {
            if (!seen.add(service.name())) {
                throw InvalidServiceDirectiveException.duplicateName(service.name());
            }
        }
    }

    @Override
    public List<String> describeDeprecatedReferences(OSSettingRequest request) {
        return List.of();
    }
}
