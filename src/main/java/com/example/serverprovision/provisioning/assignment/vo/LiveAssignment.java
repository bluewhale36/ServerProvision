package com.example.serverprovision.provisioning.assignment.vo;

import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;

/**
 * 앞으로 쓰일 수 있는 할당 하나(HF73).
 *
 * @param running 그 서버의 프로비저닝이 진행 중이면 참. 개시 전이거나 실패해 재시도를 기다리면 거짓이다
 */
public record LiveAssignment(SettingAssignmentSnapshot assignment, boolean running) {
}
