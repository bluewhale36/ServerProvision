package com.example.serverprovision.provisioning.biossetting.entity;

import com.example.serverprovision.global.entity.BaseTimeEntity;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValuesConverter;
import com.example.serverprovision.provisioning.biossetting.vo.BiosStaleValue;
import com.example.serverprovision.provisioning.domain.BiosAttribute;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import jakarta.persistence.Version;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * BIOS 세팅 템플릿. 한 메인보드의 BIOS 설정 가운데 기본값에서 바꿀 값만 담는다.
 *
 * <p>템플릿은 승인된 BIOS 펌웨어 하나를 기준으로 만든다. 편집 화면과 저장 검증이 그 펌웨어의 자료를 쓰고,
 * 기준은 작성 뒤 바뀌지 않는다. 다른 펌웨어에도 쓸 수 있으면 호환 펌웨어로 더한다.</p>
 *
 * <p>디스크 파일이 없는 데이터라 휴지통과 마커를 쓰지 않는다. 세팅 정의서의 BIOS 설정 단계가 id 로 참조하고,
 * 참조가 남은 템플릿의 삭제는 {@code BiosSettingTemplateUsageChecker} 가 막는다.</p>
 */
@Entity
@Table(name = "bios_setting_template")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BiosSettingTemplate extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 전역 유일 명칭 — guest 정의서의 템플릿 select 에서 이름만으로 식별한다(중복 409). */
    @Column(nullable = false, length = 128, unique = true)
    private String name;

    @Column(length = 1024)
    private String description;

    /** 이 템플릿을 쓸 수 있는 메인보드. 기준 펌웨어의 메인보드이고 작성 뒤 바뀌지 않는다. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    // HF26 — 사용자가 작성한 템플릿이 보드 영구 삭제로 함께 지워지지 않게 DB 는 RESTRICT(ddl/HF26_board_integrity.sql)
    @JoinColumn(name = "board_model_id", nullable = false, updatable = false)
    private BoardModel boardModel;

    /** 기준 펌웨어. 편집 화면과 저장 검증이 이 펌웨어의 자료를 쓴다. 작성 뒤에는 바뀌지 않는다. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "base_bios_id", nullable = false, updatable = false)
    private BoardBIOS baseBios;

    /** 호환 펌웨어. 기준은 들지 않는다. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "bios_setting_template_compat",
            joinColumns = @JoinColumn(name = "template_id"),
            inverseJoinColumns = @JoinColumn(name = "board_bios_id"))
    private Set<BoardBIOS> compatibleFirmwares = new LinkedHashSet<>();

    /** 변경분(diff) flat 값 집합 — coerce 후 타입 보존 JSON. */
    @Convert(converter = BiosSettingValuesConverter.class)
    @Column(name = "values_json", nullable = false, columnDefinition = "json")
    private BiosSettingValues values;

    /** 수정 화면을 연 뒤 다른 저장이나 승인 창의 호환 추가가 있었는지를 가린다(S25-6). */
    @Version
    private Long version;

    @Builder
    private BiosSettingTemplate(String name, String description, BoardBIOS baseBios, BiosSettingValues values) {
        this.name = name;
        this.description = description;
        this.baseBios = Objects.requireNonNull(baseBios, "baseBios");
        this.boardModel = baseBios.getBoardModel();
        this.values = values;
    }

    /** 호환 펌웨어의 읽기 전용 보기. 바꾸는 길은 {@link #update} 와 {@link #addCompatible} 이다. */
    public Set<BoardBIOS> getCompatibleFirmwares() {
        return Collections.unmodifiableSet(compatibleFirmwares);
    }

    public boolean isBase(BoardBIOS firmware) {
        return baseBios.getId().equals(firmware.getId());
    }

    /** 이미 호환으로 둔 펌웨어인가. */
    public boolean isCompatible(BoardBIOS firmware) {
        return compatibleFirmwares.stream().anyMatch(kept -> kept.getId().equals(firmware.getId()));
    }

    /** 기준과 호환 펌웨어의 id. 정의서가 펌웨어 하나에 템플릿 하나를 고르는 열쇠다(U10). */
    public Set<Long> declaredFirmwareIds() {
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(baseBios.getId());
        compatibleFirmwares.forEach(firmware -> ids.add(firmware.getId()));
        return ids;
    }

    /** 그 펌웨어를 기준이나 호환으로 두는가. */
    public boolean declares(Long firmwareId) {
        return declaredFirmwareIds().contains(firmwareId);
    }

    /**
     * 값이 주어진 속성 JSON 과 어긋나는 것들. 판정은 {@link BiosSettingValues#staleAgainst} 가 한다.
     */
    public List<BiosStaleValue> staleAgainst(Map<BiosAttributeName, BiosAttribute> registry) {
        return values.staleAgainst(registry);
    }

    /**
     * 수정. 값과 호환 펌웨어 목록을 통째로 바꾼다. 메인보드와 기준 펌웨어는 바뀌지 않는다.
     * 호환 목록은 같은 메인보드의 펌웨어만 받고 기준 펌웨어는 받지 않는다.
     */
    public void update(String name, String description, BiosSettingValues values, Collection<BoardBIOS> compatible) {
        compatible.forEach(this::requireCompatibleCandidate);
        this.name = name;
        this.description = description;
        this.values = values;
        Set<Long> keptIds = compatible.stream().map(BoardBIOS::getId).collect(Collectors.toSet());
        // 남는 행은 건드리지 않고 빠진 것만 지우고 새것만 더한다
        boolean changed = compatibleFirmwares.removeIf(firmware -> !keptIds.contains(firmware.getId()));
        for (BoardBIOS firmware : compatible) {
            if (!isCompatible(firmware)) {
                compatibleFirmwares.add(firmware);
                changed = true;
            }
        }
        if (changed) {
            touch();   // 호환 목록은 조인 표라 이것만 바뀌면 템플릿 행이 갱신되지 않아 수정일시가 멈춘다
        }
    }

    /**
     * 호환 펌웨어 하나를 더한다. 이름, 값, 다른 호환 펌웨어는 건드리지 않는다. BIOS 펌웨어 승인 창이 쓴다.
     *
     * @return 새로 더했으면 참. 이미 호환이면 아무것도 바꾸지 않는다
     */
    public boolean addCompatible(BoardBIOS firmware) {
        requireCompatibleCandidate(firmware);
        if (isCompatible(firmware)) {
            return false;
        }
        compatibleFirmwares.add(firmware);
        touch();
        return true;
    }

    private void requireCompatibleCandidate(BoardBIOS firmware) {
        if (isBase(firmware)) {
            throw new IllegalArgumentException("기준 펌웨어는 호환 펌웨어로 둘 수 없습니다.");
        }
        if (!boardModel.getId().equals(firmware.getBoardModel().getId())) {
            throw new IllegalArgumentException("다른 메인보드의 펌웨어는 호환 펌웨어로 둘 수 없습니다.");
        }
    }
}
