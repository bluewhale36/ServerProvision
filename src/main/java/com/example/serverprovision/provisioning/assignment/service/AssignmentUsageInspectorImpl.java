package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.provisioning.setting.service.AssignmentUsageInspector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 정의서 삭제 안내가 세는 할당 수. 셈의 기준은 자원 사용 깊이와 같은 {@link LiveAssignmentReader} 다(HF73). */
@Component
@RequiredArgsConstructor
public class AssignmentUsageInspectorImpl implements AssignmentUsageInspector {

    private final LiveAssignmentReader liveAssignments;

    @Override
    @Transactional(readOnly = true)
    public long countReferencing(Long definitionId) {
        return liveAssignments.ofDefinition(definitionId).size();
    }
}
