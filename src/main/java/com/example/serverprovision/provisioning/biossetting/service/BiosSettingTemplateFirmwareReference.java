package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.global.lifecycle.PurgeBlocker;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * BIOS 펌웨어의 영구 삭제를 막는 BIOS 세팅 템플릿. 기준으로 삼은 템플릿과 호환으로 둔 템플릿을 함께 센다.
 * 템플릿은 사용자가 작성한 내용이라 펌웨어와 함께 지우지 않는다.
 */
@Component
@RequiredArgsConstructor
public class BiosSettingTemplateFirmwareReference implements PurgeBlocker {

	private final BiosSettingTemplateRepository templateRepository;

	@Override
	public ResourceType guards() {
		return ResourceType.BIOS_BUNDLE;
	}

	@Override
	public String remainingReference(Long biosId) {
		long count = templateRepository.countByBaseBios_Id(biosId) + templateRepository.countByCompatibleFirmwares_Id(biosId);
		return count == 0 ? null : "BIOS 세팅 템플릿 " + count + " 개";
	}
}
