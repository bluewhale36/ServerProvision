package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.provisioning.assignment.entity.AssignedProcessSnapshot;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.setting.dto.request.AbstractProcessRequest;
import com.example.serverprovision.provisioning.setting.entity.SettingDefinition;
import com.example.serverprovision.provisioning.setting.entity.SettingProcess;
import com.example.serverprovision.provisioning.setting.enums.SettingProcessType;
import com.example.serverprovision.provisioning.setting.service.reference.ProcessReferenceInspector;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 정의서와 할당의 단계들이 지목한 파일 자원을 모은다. 단계마다 무엇을 지목하는지는 {@link ProcessReferenceInspector} 가 답한다. */
@Component
public class ReferencedResourceReader {

	private final Map<SettingProcessType, ProcessReferenceInspector> inspectorByType;

	public ReferencedResourceReader(List<ProcessReferenceInspector> inspectors) {
		this.inspectorByType = inspectors.stream()
				.collect(Collectors.toUnmodifiableMap(ProcessReferenceInspector::target, Function.identity()));
	}

	public Stream<ResourceKey> of(SettingDefinition definition) {
		return definition.getProcesses().stream().flatMap(this::ofProcess);
	}

	public Stream<ResourceKey> of(SettingAssignmentSnapshot assignment) {
		return assignment.getProcesses().stream().flatMap(this::ofProcess);
	}

	private Stream<ResourceKey> ofProcess(SettingProcess process) {
		return referenced(process.getProcessType(), process.getPayload().request());
	}

	private Stream<ResourceKey> ofProcess(AssignedProcessSnapshot process) {
		return referenced(process.getProcessType(), process.getPayload().request());
	}

	private Stream<ResourceKey> referenced(SettingProcessType type, AbstractProcessRequest request) {
		return Optional.ofNullable(inspectorByType.get(type)).stream()
				.flatMap(inspector -> inspector.referencedResources(request).stream())
				.filter(key -> key != null && key.resourceId() != null);
	}
}
