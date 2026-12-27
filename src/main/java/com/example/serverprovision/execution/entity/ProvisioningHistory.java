package com.example.serverprovision.execution.entity;

import com.example.serverprovision.execution.engine.firmware.FlashWaitKind;
import com.example.serverprovision.execution.enums.ProvisioningPhase;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 세부 단계 체크포인트 — 한 서버의 단계 실행 이력. guest_server 와 1:N (append-only).
 *
 * <p>U1 §D7 : 옛 {@code @OneToOne} (서버당 1행 한정 결함)을 {@code @ManyToOne} 으로 바로잡는다.
 * {@code phase} 는 {@code stepCode.getPhaseType()} 로 항상 파생되므로 별도 컬럼을 두지 않고 {@link #phase()} 로 도출한다.
 * 행 적재는 프로비저닝 엔진(Stage 4)의 책임 — U1 은 모양만 갖춘다.</p>
 */
@Entity
@Table(name = "provisioning_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class ProvisioningHistory extends BaseTimeEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "guest_server_id", nullable = false)
    private GuestServer guestServer;

    @Enumerated(EnumType.STRING)
    @Column(name = "step_code", length = 25)
    private ProvisioningPhaseStep stepCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 25)
    private ProvisioningStatus status;

    @Column(name = "status_meta", columnDefinition = "json")
    private String statusMeta;

    /** {@link ProvisioningStatus#PENDING} 상태의 경우 {@code null}. */
    @Column(name = "started_at")
    private LocalDateTime startedAt;

    /** 전체 작업이 종료되지 않았을 경우 {@code null}. */
    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    /** 운영자 수동 실패 전환 줄의 사유 코드. 판독과 펌웨어 업데이트 단계의 사건 목록이 함께 쓴다. */
    public static final String OPERATOR_ORIGIN = "operator";
    /**
     * 운영자 수동 실패 전환 행의 statusMeta(ES-2 D-5) — 옛 {@code failed_step_code} null 표식을 대체하는
     * 원장 기록. 작성(GuestServerCommandService)과 판독({@link #isOperatorOrigin})이 이 상수 하나를 공유한다.
     */
    public static final String OPERATOR_ORIGIN_META = "{\"origin\":\"" + OPERATOR_ORIGIN + "\"}";

    /** 소속 Phase — stepCode 에서 도출(별도 저장 없음, §D7). */
    public ProvisioningPhase phase() {
        return stepCode != null ? stepCode.getPhaseType() : null;
    }

    /** 자원 대기 시한 만료로 실패한 기록의 origin. 굽기를 시작하기 전의 사건이라 어느 펌웨어의 굽기 결과도 아니다. */
    public static final String HOLD_TTL_ORIGIN = "hold-ttl";

    /**
     * 자원 결손 대기의 시한 만료로 실패 전환된 기록의 statusMeta(E2-1-b). 무엇이 왜 막혔는지와 시한은 나중에
     * 되짚을 수 없어 사건 시점에 적는다. 요약에는 펌웨어 버전이 들어가므로 어떤 글자가 와도 JSON 이 되게 쓴다.
     */
    public static String holdTtlMeta(String wireSummary, java.time.Duration ttl) {
        // detail(S22-3) — 화면 사유 칸이 원인 코드("hold-ttl") 대신 읽을 문장. 코드 요약(shortage)은 원문 그대로 남긴다.
        String detail = "자원 대기 시한(" + ttl.toHours() + "시간)이 지나 실패했습니다. 자원을 되살린 뒤 재시도해야 합니다.";
        return written(metaOf(HOLD_TTL_ORIGIN).put("ttl", ttl.toString()).put("shortage", wireSummary).put("detail", detail));
    }

    /** 이 행이 자원 결손 시한 만료의 기록인가(E2-1-b) — 재시도 차단 판정이 이 사실을 읽는다. */
    public boolean isHoldTtlOrigin() {
        return statusMeta != null && statusMeta.contains("\"origin\":\"" + HOLD_TTL_ORIGIN + "\"");
    }

    /**
     * 굽기 시작 기록의 statusMeta(E2-2 D-4). 무엇을 굽는지를 여는 때에 적고, 작업 경로는 요청이 받아들여진 뒤에 적는다.
     * 굽는 동안 자원이 바뀌어도 확인 기준이 흔들리지 않고, 워커가 다음 주기에 어디까지 갔는지를 여기서 되찾으며,
     * 나중에 이 서버에 무엇을 구웠는지 되짚을 유일한 근거가 된다.
     */
    public static String flashTargetMeta(String targetVersion, Long firmwareId, String taskPath) {
        return flashTargetMeta(null, targetVersion, firmwareId, taskPath);
    }

    /**
     * 자원 이름을 함께 싣는 변형(E2-4 R7). 이름은 표시용이고 대조 재료(target)는 버전 그대로 둔다.
     * 이름과 버전은 운영자가 적는 글자라 큰따옴표가 들어올 수 있다. 이 기록이 저장되지 않으면 굽기를
     * 시작하지 못하므로, 어떤 글자가 와도 JSON 이 되게 쓴다.
     */
    public static String flashTargetMeta(String resourceName, String targetVersion, Long firmwareId, String taskPath) {
        tools.jackson.databind.node.ObjectNode meta = metaOf("flash");
        if (resourceName != null) {
            meta.put("name", resourceName);
        }
        return written(meta.put("target", targetVersion).put("firmwareId", firmwareId)
                .put("task", taskPath == null ? "" : taskPath));
    }

    /**
     * 축 종결 · 실패 행의 statusMeta(E2-2). 사유 어휘를 나누는 것은 <b>운영자가 할 일이 다르기</b>
     * 때문이다 — 파일을 볼지, 장비 상태를 볼지, 네트워크를 볼지, 주소가 어긋난 원인을 급히 찾을지가
     * 사유마다 갈린다. 뭉치면 원장을 읽고도 어디부터 봐야 할지 알 수 없다.
     */
    public static String flashOutcomeMeta(String reason, String detail) {
        return written(outcomeOf(reason, detail));
    }

    /** 실패가 닫은 대기를 함께 싣는 변형. 같은 사유가 여러 대기에서 나므로 적을 때 아는 것을 남긴다. */
    public static String flashOutcomeMeta(String reason, String detail, FlashWaitKind closedWait) {
        return written(outcomeOf(reason, detail).put("wait", closedWait.name()));
    }

    private static tools.jackson.databind.node.ObjectNode outcomeOf(String reason, String detail) {
        return metaOf(reason).put("detail", detail == null ? "" : detail);
    }

    private static tools.jackson.databind.node.ObjectNode metaOf(String origin) {
        return META_READER.createObjectNode().put("origin", origin);
    }

    /**
     * 기록의 상세를 문자열로 쓴다. 읽는 쪽과 같은 도구로 써서 큰따옴표나 줄바꿈이 든 값도 JSON 이 되게 한다.
     * status_meta 의 CHECK 는 JSON 이 아닌 행을 받지 않는다.
     */
    private static String written(tools.jackson.databind.node.ObjectNode meta) {
        return META_READER.writeValueAsString(meta);
    }

    /**
     * 굽기 기록을 결과로 닫는다. 무엇을 구웠는지는 지우지 않는다. 이름, 목표 버전, 펌웨어 id, 작업 경로를 결과와 함께 남긴다.
     * 펌웨어 id 는 BIOS 설정이 실제로 구운 펌웨어로 템플릿을 고를 때 읽는다(U10).
     * {@link #close} 는 statusMeta 를 통째로 갈아 끼운다. 그대로 쓰면 목표 버전이 닫는 순간 사라져
     * 반영 확인이 대조할 것 없이 통과한다.
     */
    public boolean closeFlash(ProvisioningStatus result, String reason, String detail, LocalDateTime at) {
        String target = flashTargetVersion();
        String task = flashTaskPath();
        String name = flashResourceName();
        Long firmwareId = flashFirmwareId();
        tools.jackson.databind.node.ObjectNode preserved = outcomeOf(reason, detail);
        if (target != null) {
            if (name != null) {
                preserved.put("name", name);
            }
            if (firmwareId != null) {
                preserved.put("firmwareId", firmwareId);
            }
            preserved.put("target", target).put("task", task == null ? "" : task);
        }
        return close(result, written(preserved), at);
    }

    /**
     * 열어 둔 굽기 시작 기록에 작업 경로를 적는다. 굽기 요청이 받아들여진 뒤에 부른다.
     * 워커가 다음 주기에 이 경로로 진행을 읽는다. 굽기 시작 기록이 아니거나 이미 닫힌 기록이면 바꾸지 않는다.
     */
    public boolean assignFlashTask(String taskPath) {
        tools.jackson.databind.JsonNode root = metaRoot();
        if (status != ProvisioningStatus.RUNNING || root == null || !"flash".equals(flashFailureReason())) {
            return false;
        }
        this.statusMeta = written(((tools.jackson.databind.node.ObjectNode) root).put("task", taskPath));
        return true;
    }

    /**
     * 열린(RUNNING) 행의 statusMeta 를 갱신한다(E3-1 D-5) — 설정 적용은 열림 뒤에 아는 사실(재부팅 시각 ·
     * pending 관찰)을 같은 행에 덧써야 다음 주기가 원장에서 상태를 복원한다. 닫힌 행은 사건 기록이라 손대지 않는다.
     * 조립 · 판독은 호출자(SettingLedger)가 JSON 으로 한다 — 목표가 맵이라 문자열 조립이 맞지 않는다.
     */
    public boolean updateRunningMeta(String statusMeta) {
        if (this.status != ProvisioningStatus.RUNNING) {
            return false;
        }
        this.statusMeta = statusMeta;
        return true;
    }

    /** 원장 meta 에서 설치 프로그램 오류 원인을 적는 키(HF56). OS 설치 원장이 쓰고 재시도 판정이 읽는다. */
    public static final String INSTALLER_CAUSE_KEY = "installerCause";

    /** 설치 프로그램 오류로 닫힌 OS 설치 행이면 그 원인 이름 — 없으면 null(HF56). */
    public String installerCause() {
        return extractMeta(INSTALLER_CAUSE_KEY);
    }

    /** 이 행이 굽기 시작 기록이면 그 Task 경로 — 없으면 null(워커가 상태를 복원할 때 읽는다). */
    public String flashTaskPath() {
        return extractMeta("task");
    }

    /** 이 행이 굽기 시작 기록이면 그 목표 버전 — 반영 확인이 이 값과 대조한다(D-4). */
    public String flashTargetVersion() {
        return extractMeta("target");
    }

    /** 이 행이 굽기 기록이면 그 펌웨어 id. U10 전에 닫힌 행에는 없어 null 이다. */
    public Long flashFirmwareId() {
        String id = extractMeta("firmwareId");
        return id != null && id.chars().allMatch(Character::isDigit) && !id.isEmpty() ? Long.valueOf(id) : null;
    }

    /** 아직 닫히지 않은 기록인가. 시작만 적혀 있고 끝난 시각이 없다. */
    public boolean isOpen() {
        return status == ProvisioningStatus.RUNNING && finishedAt == null;
    }

    /** 이 행이 굽기 기록인가. 굽기 기록은 닫힌 뒤에도 목표 버전을 갖고, 그 자리에서 적는 단발 행에는 없다. */
    public boolean isFlashRecord() {
        return flashTargetVersion() != null;
    }

    /** 굽기 요청이 받아들여져 작업 경로가 적힌 굽기 기록인가. 거절된 요청과 결과를 모르는 요청에는 경로가 없다. */
    public boolean hasFlashTask() {
        String task = flashTaskPath();
        return task != null && !task.isBlank();
    }

    /** 이 행의 사유 코드 — 화면이 무엇 때문에 멈췄는지 가릴 때 읽는다(E2-2). */
    public String flashFailureReason() {
        return extractMeta("origin");
    }

    /** 이 실패 줄이 닫은 대기. 적지 않은 줄이면 비어 있다. */
    public java.util.Optional<FlashWaitKind> flashClosedWait() {
        return FlashWaitKind.ofName(extractMeta("wait"));
    }

    /** 이 행이 굽기 기록이면 그 자원 이름(E2-4 R7) — 없으면 null(구 행 호환 · 화면은 버전만 표기). */
    public String flashResourceName() {
        return extractMeta("name");
    }

    /**
     * 화면용 사유 한 줄(E2-4 R5) — detail(사람 문구) 우선, 없으면 origin 코드. flash · setting 계열이
     * 같은 두 키를 쓰므로 판독 하나로 통일된다. 시작 마커(flash · setting)와 운영자 마커는 사유가 아니라 제외.
     */
    public String displayNote() {
        String detail = extractMeta("detail");
        if (detail != null && !detail.isBlank()) {
            return detail;
        }
        String origin = extractMeta("origin");
        if (origin != null && !origin.isBlank()
                && !"flash".equals(origin) && !"setting".equals(origin) && !"operator".equals(origin)) {
            return origin;
        }
        return absorbedNote();
    }

    /**
     * 관용 흡수 목록(E3.5-5-a CP5 F-1) — 진단 소비가 적재를 생략한 축(placeholder 필터 · 시리얼 중복 ·
     * raid(TOOL_MISSING) 등)은 INFORMATION_PERSISTING 행의 {@code filtered} 배열에 남는다. 사유 detail · origin 이
     * 없을 때의 폴백으로 한 줄에 잇는다 — 운영자가 DB 를 열지 않아도 "왜 비었는지" 를 이력 표에서 본다.
     */
    private String absorbedNote() {
        tools.jackson.databind.JsonNode root = metaRoot();
        if (root == null) {
            return null;
        }
        tools.jackson.databind.JsonNode filtered = root.path("filtered");
        if (!filtered.isArray() || filtered.isEmpty()) {
            return null;
        }
        java.util.List<String> items = new java.util.ArrayList<>();
        filtered.forEach(n -> {
            if (n.isValueNode()) {
                items.add(n.asString());
            }
        });
        return items.isEmpty() ? null : String.join(" · ", items);
    }

    private static final java.util.regex.Pattern AGENT_REASON_CODE = java.util.regex.Pattern.compile("[A-Z0-9_]{1,40}");

    /** 진단 환경이 실패 보고에 실은 사유 코드. 게스트가 보낸 값이라 코드 꼴일 때만 돌려주어 로그에 그대로 적을 수 있게 한다. */
    public java.util.Optional<String> agentFailureReason() {
        return java.util.Optional.ofNullable(extractMeta("reason")).filter(r -> AGENT_REASON_CODE.matcher(r).matches());
    }

    /** 사람이 읽을 상세 — 사유만으로는 부족한 맥락(목표 버전 · 확인값 등). */
    public String flashDetail() {
        return extractMeta("detail");
    }

    private static final tools.jackson.databind.ObjectMapper META_READER = new tools.jackson.databind.ObjectMapper();

    /**
     * statusMeta 의 <b>최상위</b> 문자열 필드 하나. 옛 얕은 문자열 탐색은 게스트 원문 보고(INFORMATION_COLLECTING)에
     * 중첩된 {@code raid.detail} 을 그 행의 사유로 주워 왔다(E3.5-5-a CP5 F-2) — 원장 사유는 서버가 조립한 최상위 키뿐이므로
     * JSON 으로 읽어 최상위만 본다. 평문 · 손상 메타는 판독할 것이 없어 null.
     */
    private String extractMeta(String field) {
        tools.jackson.databind.JsonNode root = metaRoot();
        if (root == null) {
            return null;
        }
        tools.jackson.databind.JsonNode v = root.path(field);
        return v.isValueNode() && !v.isNull() ? v.asString() : null;
    }

    private tools.jackson.databind.JsonNode metaRoot() {
        if (statusMeta == null || statusMeta.isBlank()) {
            return null;
        }
        try {
            tools.jackson.databind.JsonNode node = META_READER.readTree(statusMeta);
            return node != null && node.isObject() ? node : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 이 행이 운영자 액션의 기록인가(ES-2 D-5) — 화면의 '운영자 전환' 구분이 이 판정을 파생한다. */
    public boolean isOperatorOrigin() {
        return statusMeta != null && statusMeta.contains("\"origin\":\"" + OPERATOR_ORIGIN + "\"");
    }

    /**
     * 수동 실패 전환의 표식 행이 같은 단계에서 같은 시각에 닫힌 다른 행과 겹치는가(HF63). OS 설치처럼 실행기가 열린 행을 같은 시각에 닫는 단계에서
     * 같은 사건이 두 줄로 보이므로 세부 단계 표에서만 접는다. 원장과 실패 지점 판독은 표식 행을 그대로 쓴다.
     */
    public boolean isOperatorMarkOverlapping(List<ProvisioningHistory> history) {
        return isOperatorOrigin() && status == ProvisioningStatus.FAILED && finishedAt != null && finishedAt.equals(startedAt)
                && history.stream().anyMatch(other -> other != this && other.phase() == phase() && finishedAt.equals(other.getFinishedAt()));
    }

    /**
     * 단발 기록 팩토리(E1-0a, DEC-3) — "판정 즉시 적재" 되는 서버 측 step 은 시작 = 종료 시각이다.
     * ID 생성(UUID v7 — PK 클러스터링)까지 캡슐화해 적재자마다의 ID 조립 중복을 막는다.
     */
    public static ProvisioningHistory instant(
            GuestServer guestServer, ProvisioningPhaseStep stepCode,
            ProvisioningStatus status, String statusMeta, LocalDateTime at) {
        return ProvisioningHistory.builder()
                .id(org.hibernate.id.uuid.UuidVersion7Strategy.INSTANCE.generateUuid(null))
                .guestServer(guestServer)
                .stepCode(stepCode)
                .status(status)
                .statusMeta(statusMeta)
                .startedAt(at)
                .finishedAt(at)
                .build();
    }

    /** 게스트 실행 step 의 열림 팩토리(E1-0b, DEC-3) — 시작 보고 시점에 RUNNING 으로 생성된다. */
    public static ProvisioningHistory openRunning(GuestServer guestServer, ProvisioningPhaseStep stepCode, LocalDateTime at) {
        return openRunning(guestServer, stepCode, at, null);
    }

    /**
     * 여는 시점에 이미 알고 있는 사실을 함께 싣는 변형. 굽기는 무엇을 굽는지가 그때 정해진다.
     * 굽기의 작업 경로는 이 기록이 커밋되고 요청이 받아들여진 뒤에 {@link #assignFlashTask} 가 다른 트랜잭션에서 적는다.
     * 그 사이에는 작업 경로가 빈 열린 기록이 있다. 결과를 적지 못하면 그대로 남고, 굽기 시한이 지난 뒤 실패로 닫힌다.
     */
    public static ProvisioningHistory openRunning(GuestServer guestServer, ProvisioningPhaseStep stepCode,
                                                  LocalDateTime at, String statusMeta) {
        return ProvisioningHistory.builder()
                .statusMeta(statusMeta)
                .id(org.hibernate.id.uuid.UuidVersion7Strategy.INSTANCE.generateUuid(null))
                .guestServer(guestServer)
                .stepCode(stepCode)
                .status(ProvisioningStatus.RUNNING)
                .startedAt(at)
                .build();
    }

    /**
     * 종료 보고(닫힘) — append-only 원장에서 허용되는 유일한 행 갱신(RUNNING → 종결 1회).
     * 이미 종결된 행이면 아무것도 바꾸지 않고 {@code false} — 중복 종료 보고 no-op 멱등의 실체.
     * meta 는 {@link #storableMeta} 로 정규화한다 — {@code status_meta} 컬럼의 {@code CHECK (json_valid(...))} 때문에
     * JSON 이 아닌 원문(잘린 전송 · 셸 출력 혼입)은 그대로 넣으면 커밋이 깨져 원문도 남지 않았다(HF11 CP5 F-1).
     */
    public boolean close(ProvisioningStatus result, String statusMeta, LocalDateTime at) {
        if (this.finishedAt != null) {
            return false;
        }
        this.status = result;
        this.statusMeta = storableMeta(statusMeta);
        this.finishedAt = at;
        return true;
    }

    /**
     * 진행이 멈춰 더 이어지지 않을 열린 기록을 실패로 닫는다(HF71). 무엇을 하던 기록인지(목표, 항목별 결과)는 지우지 않고 까닭만 더한다.
     *
     * @param why 화면의 사유 칸에 보일 말
     */
    public boolean closeHalted(String why, LocalDateTime at) {
        tools.jackson.databind.JsonNode root = metaRoot();
        tools.jackson.databind.node.ObjectNode meta = root == null ? META_READER.createObjectNode()
                : (tools.jackson.databind.node.ObjectNode) root;
        return close(ProvisioningStatus.FAILED, written(meta.put("detail", why)), at);
    }

    /**
     * 원장에 넣을 수 있는 형태로 — 공백뿐이면 null(메타 없음 · {@code json_valid('')} 는 0 이라 빈 문자열도 CHECK 에 걸린다),
     * 유효한 JSON 이면 그대로, 아니면 JSON 문자열로 감싼다(원문 보존 · CHECK 통과).
     * 감싼 값은 객체가 아니므로 판독기({@link #displayNote} 등)와 진단 파서는 "해석 불가" 로 다룬다 — 관용 원칙 그대로다.
     */
    static String storableMeta(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            META_READER.readTree(raw);
            return raw;
        } catch (RuntimeException notJson) {
            return META_READER.writeValueAsString(raw);
        }
    }
}
