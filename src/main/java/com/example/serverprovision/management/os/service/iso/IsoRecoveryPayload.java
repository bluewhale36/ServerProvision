package com.example.serverprovision.management.os.service.iso;

import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.orphan.OrphanRecoveryPayload;

import java.nio.file.Path;

/**
 * ISO 등록 재시도에 필요한 ISO-도메인 전용 데이터.
 *
 * <p>공통 격리 컬럼(parentId=osMetadataId · resolvedPath · originalFilename · registerExisting) 외에,
 * {@code PreparedIsoRegistration} 재구성에 필요한 ISO 전용 값({@code description} · {@code clientHash} · {@code name})만 담는다.</p>
 *
 * <p>이름 칼럼이 생기기 전에 격리된 행의 JSON 에는 {@code name} 이 없어 null 로 읽힌다.</p>
 */
public record IsoRecoveryPayload(String description, String clientHash, String name) implements OrphanRecoveryPayload {

	/** 이름 칼럼 길이. 기존 행을 채우는 DDL 과 같이 파일 이름을 이 길이로 자른다. */
	private static final int NAME_MAX_LENGTH = 128;

	/** 재시도에 쓸 ISO 이름. 격리 때 이름이 없던 행이면 등록 경로의 파일 이름을 쓴다. */
	public String nameOr(String resolvedPath) {
		if (name != null && !name.isBlank()) return name;
		String fileName = Path.of(resolvedPath).getFileName().toString();
		return fileName.length() > NAME_MAX_LENGTH ? fileName.substring(0, NAME_MAX_LENGTH) : fileName;
	}

	@Override
	public ResourceType resourceType() {
		return ResourceType.OS_ISO;
	}
}
