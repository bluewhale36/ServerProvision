package com.example.serverprovision.provisioning.setting.dto.request;

import com.example.serverprovision.management.raidcard.enums.RaidChipFamily;
import com.example.serverprovision.management.raidcard.enums.RaidLevel;
import com.example.serverprovision.management.raidcard.vo.DrivesPerSpan;
import com.example.serverprovision.provisioning.setting.enums.DiskGroupRole;
import com.example.serverprovision.provisioning.setting.enums.DiskTransportRequirement;
import com.example.serverprovision.provisioning.setting.enums.DiskTypeRequirement;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 디스크 묶음 규칙 한 줄 — {@code {RAID 레벨, 디스크 종류, 전송 방식, 용량, 개수, 역할}} (U4-1-1 · U4-1-2, U4-1 토론 E1 · E22 · E15).
 *
 * <p><b>묶음은 볼륨 하나의 명세가 아니라 규칙이다</b>(E18 · E19) — 조건에 맞는 조합 전부에 적용되어 볼륨이
 * 여러 개 생길 수 있다. 그 매칭은 실행(E)의 몫이고 정의서는 규칙만 적는다.</p>
 *
 * <p>{@code raidLevel} 이 {@code null} 이면 <b>RAID 없음</b>(E5) — 그 묶음을 RAID 로 묶지 않고 디스크를 그대로
 * 쓴다. 이 축에는 '없음' 외의 다른 의도가 없어 {@code BoardModelSelectionRequest} 같은 mode 래퍼를 두지
 * 않았고, {@link RaidLevel} 에 NONE 상수를 더하지도 않았다 — 그 enum 은 "카드가 만들 수 있는 것" 의 집합이라
 * '안 만든다' 를 상수로 두면 카드 등록 화면의 지원 레벨 선택지에도 나타난다(U4-1-1 D2).</p>
 */
public record DiskGroupRuleRequest(

        RaidLevel raidLevel,

        @NotNull(message = "디스크 종류는 필수 값입니다.")
        DiskTypeRequirement diskType,

        @NotNull(message = "전송 방식은 필수 값입니다.")
        DiskTransportRequirement transport,

        @NotNull(message = "용량 조건은 필수 값입니다.")
        @Valid
        DiskCapacityRequirement capacity,

        @NotNull(message = "개수 조건은 필수 값입니다.")
        @Valid
        DiskCountRequirement count,

        /**
         * 여섯째 축(U4-1-2) — 이 규칙의 볼륨을 어느 영역에 둘지. 중복 판정({@code DiskGroupRules.identity})에는
         * 넣지 않는다 — 다섯 축이 같으면 같은 디스크 집합을 두 규칙이 겹쳐 잡는 것이라 역할이 달라도 중복이다.
         */
        @NotNull(message = "역할은 필수 값입니다.")
        DiskGroupRole role,

        /**
         * VD 파라미터 8축(E3.5-6) — MegaRAID 전용. 축마다 값이 항상 있고(비운 축은 HII 기본값으로 채워진다)
         * {@code null} 은 "이 묶음에 축이 없다"(IR 카드 · RAID 없음 · 구 저장본 — 구 저장본은 계획이 기본값으로 본다).
         * 중복 판정({@code DiskGroupRules.identity})에는 넣지 않는다 — {@code role} 불포함과 같은 사유.
         */
        @Valid
        VdParameters vdParameters,

        /**
         * 스팬당 디스크 수(R17-1) — MegaRAID RAID10 묶음에서만 지정한다(규칙 10). {@code null} = 지정 없음(구 저장본 ·
         * 다른 레벨 · IR 카드) — 계획은 계열의 기본(2)으로 본다. 중복 판정에는 넣지 않는다({@code vdParameters} 와 같은 사유).
         */
        DrivesPerSpan drivesPerSpan
) {

    @JsonCreator
    public DiskGroupRuleRequest(
            @JsonProperty("raidLevel") RaidLevel raidLevel,
            @JsonProperty("diskType")  DiskTypeRequirement diskType,
            @JsonProperty("transport") DiskTransportRequirement transport,
            @JsonProperty("capacity")  DiskCapacityRequirement capacity,
            @JsonProperty("count")        DiskCountRequirement count,
            @JsonProperty("role")         DiskGroupRole role,
            @JsonProperty("vdParameters") VdParameters vdParameters,
            @JsonProperty("drivesPerSpan") DrivesPerSpan drivesPerSpan
    ) {
        this.raidLevel    = raidLevel;
        this.diskType     = diskType;
        this.transport    = transport;
        this.capacity     = capacity;
        this.count        = count;
        this.role         = role;
        this.vdParameters = vdParameters;
        this.drivesPerSpan = drivesPerSpan;
    }

    /** 7-인자 호환 생성자 — 스팬 지정 없음(R17-1 이전 저장본 · 기존 테스트 픽스처와 동형). */
    public DiskGroupRuleRequest(RaidLevel raidLevel, DiskTypeRequirement diskType,
                                DiskTransportRequirement transport, DiskCapacityRequirement capacity,
                                DiskCountRequirement count, DiskGroupRole role, VdParameters vdParameters) {
        this(raidLevel, diskType, transport, capacity, count, role, vdParameters, null);
    }

    /** 6-인자 호환 생성자 — VD 파라미터 축 없음(구 저장본 · 기존 테스트 픽스처와 동형). */
    public DiskGroupRuleRequest(RaidLevel raidLevel, DiskTypeRequirement diskType,
                                DiskTransportRequirement transport, DiskCapacityRequirement capacity,
                                DiskCountRequirement count, DiskGroupRole role) {
        this(raidLevel, diskType, transport, capacity, count, role, null, null);
    }

    /** 스팬을 지정했는가 — 규칙 10(MegaRAID RAID10 만)의 판정 재료. */
    @JsonIgnore
    public boolean hasDrivesPerSpan() {
        return drivesPerSpan != null;
    }

    /**
     * 집행에 실리는 VD 파라미터 — 지원 계열(MegaRAID)의 RAID 묶음은 축을 실어 오지 않은 구 저장본도 기본값을 싣는다.
     * 계획(RaidPlanner)과 상세 화면이 같은 값을 보이도록 여기서 한 번만 정한다. 축이 없는 계열 · RAID 미구성 묶음은 null.
     */
    @JsonIgnore
    public VdParameters effectiveVdParameters(RaidChipFamily family) {
        if (family == null || !family.supportsVdParameters() || !buildsRaid()) {
            return null;
        }
        return vdParameters == null ? VdParameters.DEFAULTS : vdParameters;
    }

    /** VD 파라미터 축을 실어 왔는가 — 지원 계열 · RAID 구성 가드(DiskGroupRules 9 번)의 판정 재료. */
    @JsonIgnore
    public boolean hasVdParameters() {
        return vdParameters != null;
    }

    /** 이 묶음이 RAID 를 구성하는가 — RAID 카드 요구(E6)와 레벨 판정의 출발점. */
    @JsonIgnore
    public boolean buildsRaid() {
        return raidLevel != null;
    }

    /** OS 영역으로 고정한 규칙인가 — 정의서당 최대 1(U4-1-2 D2, {@code DiskGroupRules} 7 번). */
    @JsonIgnore
    public boolean isOsFixed() {
        return role == DiskGroupRole.OS;
    }

    /**
     * 이 묶음이 만드는 볼륨 하나의 <b>유효 용량 하한</b>(바이트) — 용량이 자동 탐지면 알 수 없어 empty (U4-1-3 D7).
     * RAID 없음은 디스크 1 장이 볼륨이고, RAID 는 {@code RaidLevel.usableDisks(n) × 1 장 용량} 이다. 개수가 'n 개 이상' 이면
     * n 이 하한이고 유효 디스크 수는 n 에 단조 증가라 결과도 하한이다.
     */
    @JsonIgnore
    public java.util.OptionalLong usableCapacityLowerBoundBytes() {
        if (capacity == null || capacity.isAuto() || capacity.size() == null || capacity.unit() == null || count == null) {
            return java.util.OptionalLong.empty();
        }
        long perDisk = capacity.unit().toBytes(capacity.size());
        if (!buildsRaid()) {
            return java.util.OptionalLong.of(perDisk);
        }
        int usable = raidLevel.usableDisks(count.value());
        return usable <= 0 ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(perDisk * usable);
    }
}
