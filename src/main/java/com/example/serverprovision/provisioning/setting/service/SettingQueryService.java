package com.example.serverprovision.provisioning.setting.service;

import com.example.serverprovision.provisioning.setting.dto.response.BiosTemplateOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.PartitionPresetResponse;
import com.example.serverprovision.provisioning.setting.dto.response.ReferencedDefinitionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingBoardOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingDetailResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingOSOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingSummaryResponse;
import com.example.serverprovision.provisioning.setting.dto.response.SettingRaidCardOptionGroupResponse;
import com.example.serverprovision.provisioning.setting.dto.response.TimezoneRegionResponse;
import com.example.serverprovision.provisioning.setting.dto.response.WindowsImageOptionResponse;
import com.example.serverprovision.provisioning.setting.dto.request.SettingListQuery;
import com.example.serverprovision.provisioning.setting.exception.SettingNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * 세팅 정의서 조회 계약 — 컨트롤러는 이 인터페이스만 본다.
 * (U2-1 스텁 → U2-3 에서 {@link JpaSettingQueryService} 실영속 구현으로 대체 완료)
 */
public interface SettingQueryService {

    /**
     * 정의서 목록 한 쪽(S8-1) — 조회 띠의 조건({@code SettingListQuery})으로 거르고 정렬해 {@code pageable} 의 쪽만 읽는다.
     * 삭제분은 {@code includeDeleted} 일 때만 섞인다(휴지통 토글, U3-2-b DEC-F · os 선례).
     */
    Page<SettingSummaryResponse> search(SettingListQuery query, Pageable pageable);

    /**
     * 할당 가능한 정의서 목록(U3-2-b DEC-G) — 게스트 서버 상세의 할당 · 재할당 드롭다운 선택지.
     * 차단 판정은 도메인 SSOT {@code SettingDefinition.assignBlockReason()} 이라 서버 가드와 같은 기준이다
     * (삭제 · 비활성 제외). deprecated 는 차단이 아니므로 포함되며 응답 플래그로 경고만 표시한다.
     */
    List<SettingSummaryResponse> findAssignable();

    /**
     * 할당 가능한 정의서 중 목록 조회 조건에 맞는 것(R20) — 정의서 고르기 모달의 검색. 이름 · 단계 · 생성 일시는 목록 화면과 같은
     * {@code SettingSpecifications} 로 DB 에서 거르고, 그 위에 {@link #findAssignable()} 과 같은 차단 판정을 얹는다.
     */
    List<SettingSummaryResponse> findAssignable(SettingListQuery query);

    /**
     * @throws SettingNotFoundException 해당 id 의 정의서가 없을 때 (advice 404)
     */
    SettingDetailResponse findDetail(Long id);

    /**
     * 여러 정의서의 상세를 한 번에 (U3-5-b) — 정의서 선택 모달의 우측 패널을 전부 미리 렌더하는 데 쓴다.
     *
     * <p>{@link #findDetail(Long)} 을 목록만큼 반복 호출하지 않는 이유는 그 편이 호출 수만큼 트랜잭션을
     * 여는 형태이기 때문이다. 여기서는 한 트랜잭션 안에서 한 번에 읽는다.</p>
     *
     * <p><b>없는 id 는 예외 대신 결과에서 빠진다.</b> 호출자가 방금 받은 선택지에서 뽑은 id 를 넘기므로 빠진
     * 것은 그 사이에 삭제됐다는 뜻이고, 삭제된 정의서를 목록에서 빼는 것은 이미 정해진 규칙이다
     * (U3-2-b DEC-G). 사용자가 지정한 id 를 확인하는 자리가 아니라 화면 재료를 모으는 자리다.</p>
     */
    List<SettingDetailResponse> findDetailsOf(List<Long> ids);

    /**
     * 소프트참조가 가리키는 정의서 한 건을 지금 해석한다 (U3-5-d) — 그룹 표준이 쓴다.
     *
     * <p>{@link #findDetail(Long)} 과 달리 <b>없어도 예외를 던지지 않는다.</b> 표준은 참조 무결성 없이
     * id 만 들고 있으므로 가리키던 정의서가 사라지는 것이 정상 상태이고, 그때도 화면은 표준 절을 그려
     * 해제 버튼을 내야 하기 때문이다. 대신 부재와 차단 사유를 응답의 값으로 담는다.</p>
     *
     * <p>차단 판정은 {@link #findAssignable()} 과 같은 도메인 SSOT
     * {@code SettingDefinition.assignBlockReason()} 이다 — 표준으로 지정할 수 있는 정의서와 서버에
     * 할당할 수 있는 정의서가 같은 기준으로 갈린다.</p>
     */
    ReferencedDefinitionResponse resolveReference(Long definitionId);

    /** 펌웨어 업데이트 단계 폼의 보드/BIOS/BMC 선택지 — 제조사(Vendor) 그룹. */
    List<SettingBoardOptionGroupResponse> findBoardOptions();

    /** BASIC_SETTING 단계 폼의 BIOS 세팅 템플릿 선택지. */
    List<BiosTemplateOptionResponse> findBiosTemplateOptions();

    /** OS 설치/OS 설정 단계 폼의 OS·환경·패키지그룹 선택지 — OS 유형(OSName) 그룹. */
    List<SettingOSOptionGroupResponse> findOSOptions();

    /** 타임존 선택지 — IANA 대륙별 도시 목록(JVM tzdb, 계열 무관 공통). */
    List<TimezoneRegionResponse> findTimezoneOptions();

    /**
     * Windows 설치 이미지 선택지(E4-1-a-2) — 설치 소스의 install.wim 에서 채집한 목록. 소스가 준비되지 않으면
     * 빈 목록이며, 그때는 {@code SettingOSOptionResponse.installBlockReason} 이 Windows 옵션 자체를 막는다.
     */
    List<WindowsImageOptionResponse> findWindowsImageOptions();

    /** OS 설치 단계 폼의 RAID 카드 선택지 — 제조사 그룹, disabled 배제 · deprecated 포함 (U4-1-1). */
    List<SettingRaidCardOptionGroupResponse> findRaidCardOptions();

    /** OS 별 권장 파티션 프리셋 — 계열 무관 고정(사용자 확정 2026-07-11: ext4 기본, 분기하지 않음). */
    List<PartitionPresetResponse> findDefaultPartitions(String osName);
}
