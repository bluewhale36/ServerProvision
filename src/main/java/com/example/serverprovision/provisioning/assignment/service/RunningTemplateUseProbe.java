package com.example.serverprovision.provisioning.assignment.service;

import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.vo.LiveAssignment;
import com.example.serverprovision.provisioning.biossetting.BiosSettingTemplateRunningUseProbe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 진행 중인 서버가 쓰는 BIOS 세팅 템플릿인가(HF74). BIOS 설정 단계는 그 서버의 메인보드 몫 템플릿이 모두 남아 있어야
 * 값을 정하므로, 할당할 때 얼린 템플릿 가운데 그 메인보드의 것을 본다.
 */
@Component
@RequiredArgsConstructor
public class RunningTemplateUseProbe implements BiosSettingTemplateRunningUseProbe {

    private final LiveAssignmentReader liveAssignments;
    private final GuestServerDetailRepository guestServerDetailRepository;

    @Override
    @Transactional(readOnly = true)
    public boolean isUsedByRunningServer(Long templateId) {
        return liveAssignments.all().stream()
                .filter(LiveAssignment::running)
                .map(LiveAssignment::assignment)
                .anyMatch(assignment -> uses(assignment, templateId));
    }

    private boolean uses(SettingAssignmentSnapshot assignment, Long templateId) {
        return guestServerDetailRepository.findByServerIdWithBoardModel(assignment.getGuestServer().getId())
                .stream()
                .flatMap(detail -> assignment.frozenTemplatesFor(detail.getBoardModel().getId()).stream())
                .anyMatch(template -> template.templateId().equals(templateId));
    }
}
