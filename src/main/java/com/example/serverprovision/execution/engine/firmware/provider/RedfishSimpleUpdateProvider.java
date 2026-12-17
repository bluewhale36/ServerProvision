package com.example.serverprovision.execution.engine.firmware.provider;

import com.example.serverprovision.execution.engine.firmware.BmcIdentity;
import com.example.serverprovision.execution.engine.firmware.IdentityCheck;
import com.example.serverprovision.execution.engine.firmware.IdentityFailure;
import com.example.serverprovision.execution.engine.firmware.FirmwareAxis;
import com.example.serverprovision.execution.engine.firmware.FirmwareUpdateProvider;
import com.example.serverprovision.execution.engine.firmware.FlashProgress;
import com.example.serverprovision.execution.engine.firmware.FlashRequestOutcome;
import com.example.serverprovision.execution.engine.firmware.FlashTaskLookup;
import com.example.serverprovision.execution.engine.firmware.FlashTaskState;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.global.redfish.RedfishError;
import com.example.serverprovision.global.redfish.RedfishRequestException;
import com.example.serverprovision.global.redfish.RedfishTarget;
import com.example.serverprovision.global.redfish.RedfishUpdateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.StreamSupport;

/**
 * Redfish SimpleUpdate 흐름의 집행 구현(E2-2) — 굽는 것도 확인하는 것도 BMC 를 거친다.
 *
 * <p>분할 축이 제조사가 아니라 흐름이라는 것이 여기서 드러난다 — 이 구현체는 "SimpleUpdate 로 굽고
 * FirmwareInventory 로 확인하는" 흐름 하나이며 GIGABYTE 4종이 그 하나를 공유한다. 다른 벤더가 같은
 * 흐름을 쓰면 코드가 늘지 않고, 다른 흐름을 쓰는 보드가 오면 그 흐름의 구현체가 빈으로 등록된다.</p>
 *
 * <p>벤더 확장 필드를 읽는 곳이 이 클래스뿐인 것도 같은 이유다 — 보드 시리얼이 표준 자리에 없어서
 * 흐름마다 대조 방법이 달라지는데, 그 지식이 저수준 클라이언트로 새면 global 이 벤더를 알게 된다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedfishSimpleUpdateProvider implements FirmwareUpdateProvider {

    /**
     * 보드 시리얼이 실린 벤더 확장 경로. 실측(E0-4-2)에서 같은 응답의 표준 {@code SerialNumber} ·
     * {@code PartNumber} · {@code SKU} 는 전부 더미였고 실제 값은 여기에만 있었다.
     */
    private static final String OEM_NODE = "Oem";
    private static final String OEM_VENDOR_NODE = "GBTChassisOemProperty";
    private static final String OEM_SERIAL_FIELD = "Board Serial Number";

    private final RedfishUpdateService updateService;

    @Override
    public boolean supports(GuestServer server, GuestServerDetail detail) {
        // 이 흐름은 BMC 를 통해서만 성립한다 — 없으면 굽지도 확인하지도 못하므로 지원하지 않는다고 답한다.
        return detail != null && detail.getBmcIp() != null;
    }

    @Override
    public BmcIdentity verifyIdentity(RedfishTarget target, String expectedBoardSerial) {
        return checkIdentity(target, expectedBoardSerial).identity();
    }

    @Override
    public IdentityCheck checkIdentity(RedfishTarget target, String expectedBoardSerial) {
        if (expectedBoardSerial == null || expectedBoardSerial.isBlank()) {
            // 대조할 기준이 없다 — 확인했다고 말할 수 없으므로 도달 불가와 같이 다룬다(굽지 않는다).
            return IdentityCheck.unreachable(IdentityFailure.NO_EXPECTED_SERIAL);
        }
        try {
            String actual = boardSerialOf(updateService.chassis(target));
            if (actual == null || actual.isBlank()) {
                return IdentityCheck.unreachable(IdentityFailure.RESPONDED_WITHOUT_IDENTITY);
            }
            return expectedBoardSerial.trim().equalsIgnoreCase(actual.trim())
                    ? IdentityCheck.matched()
                    : IdentityCheck.mismatched();
        } catch (RedfishRequestException e) {
            // 태그가 [flash] 가 아닌 이유: 신원 판정은 E3-1 부터 설정 phase 도 지나는 공유 자리다(CP5 F-2).
            log.info("[bmc] {} — 신원 확인 응답 없음 : {}", target.bmcIp(), e.getMessage());
            // 연결과 자격의 실패는 다음 요청도 같은 까닭으로 실패한다. 그 문장만 실어 운영자 조작의 사유로 쓴다.
            String cause = e.getError().resourceSpecific() ? null : e.getError().getUserMessage();
            return IdentityCheck.unreachable(e.unanswered()
                    ? IdentityFailure.NOT_CONNECTED : IdentityFailure.RESPONDED_WITHOUT_IDENTITY, cause);
        }
    }

    @Override
    public FlashRequestOutcome startFlash(RedfishTarget target, FirmwareAxis axis, String imageUri) {
        try {
            FlashRequestOutcome outcome = FlashRequestOutcome.ofTaskPath(
                    updateService.simpleUpdate(target, axis.getUpdateComponent(), imageUri));
            if (outcome instanceof FlashRequestOutcome.Unanswered) {
                // 예외 없이 미수신이 되는 유일한 길이다. 다음 주기가 왜 BMC 를 조회하는지 로그만으로 알 수 있게 남긴다.
                log.warn("[flash] {} — {} 굽기 요청의 응답에 작업 경로가 없다. 접수됐는지 BMC 의 갱신 Task 로 확인한다",
                        target.bmcIp(), axis.label());
            }
            return outcome;
        } catch (RedfishRequestException e) {
            log.warn("[flash] {} — {} 굽기 요청 실패 : {}", target.bmcIp(), axis.label(), e.getMessage());
            // 적용되지 않은 것이 확실할 때만 거절이다. 그 밖에는 BMC 가 요청을 받아 굽는 중일 수 있다.
            return e.notApplied() ? new FlashRequestOutcome.Refused() : new FlashRequestOutcome.Unanswered();
        }
    }

    /** AMI 확장 {@code UpdateService.AMIUpdateService.UpdateInformation} 에서 굽기 진행률을 읽는다 — 못 읽으면 empty(관측일 뿐). */
    @Override
    public Optional<FlashProgress> pollProgress(RedfishTarget target) {
        try {
            return FlashProgress.parse(updateService.updateService(target));
        } catch (RedfishRequestException e) {
            return Optional.empty();
        }
    }

    /** SimpleUpdate 202 Location 의 경로 형태(AMI) — 작업이 종결되면 소멸(404)한다. */
    private static final String TASK_MONITOR_SEGMENT = "/TaskMonitors/";
    private static final String TASK_SEGMENT = "/Tasks/";

    @Override
    public FlashTaskState pollTask(RedfishTarget target, String taskPath) {
        try {
            return stateOf(updateService.task(target, taskPath));
        } catch (RedfishRequestException e) {
            // TaskMonitor 소멸(404) 후의 최종 상태는 같은 번호의 Tasks/N 이 든다 — 재기동 관용으로
            // 흡수하면 즉시 실패도 시한까지 헛폴링한다(2026-08-25 실기).
            if (e.getError() == RedfishError.NOT_FOUND && taskPath.contains(TASK_MONITOR_SEGMENT)) {
                return finalStateAfterMonitorGone(target, taskPath);
            }
            // 조회로 찾아 적은 경로는 Task 경로다. 그 Task 가 사라졌을 때도 마지막 상태를 목록에서 찾는다.
            // Task 경로의 번호는 그 Task 자신의 번호다. 번호가 더 작은 Task 는 앞선 굽기의 것이라 판정에 쓰지 않는다.
            if (e.getError() == RedfishError.NOT_FOUND) {
                return latestUpdateTaskState(target, taskPath, ownTaskNumber(taskPath));
            }
            // BMC 가 굽기를 마친 직후 스스로 재기동하는 구간이다 — 즉시 실패로 보면 정상 완료를 뒤집는다.
            return unreadOf(e);
        }
    }

    /** 조회가 실패한 까닭을 접촉으로 가른다. 답을 받지 못했으면 닿지 못한 것이고, 오류로 답했으면 닿은 것이다. */
    private static FlashTaskState unreadOf(RedfishRequestException e) {
        return e.unanswered() ? FlashTaskState.UNREACHABLE : FlashTaskState.UNREADABLE;
    }

    private static final String TASK_COLLECTION_PATH = "/redfish/v1/TaskService/Tasks";
    private static final java.util.regex.Pattern TRAILING_NUMBER = java.util.regex.Pattern.compile("/(\\d+)$");

    /**
     * TaskMonitor 소멸 후의 최종 상태. 같은 번호의 Tasks/N 을 먼저 보고, 그것도 없으면 컬렉션의 최신 Task 를
     * 읽는다 — TaskMonitor 채번은 전원 Reset 도 소비하므로 Task Id 와 어긋날 수 있다(2026-08-27 실기:
     * Monitor 12 · Task 11). 최신 Task 가 UpdateService 것일 때만 판정에 쓴다.
     */
    private FlashTaskState finalStateAfterMonitorGone(RedfishTarget target, String monitorPath) {
        try {
            return stateOf(updateService.task(target, monitorPath.replace(TASK_MONITOR_SEGMENT, TASK_SEGMENT)));
        } catch (RedfishRequestException sameNumber) {
            if (sameNumber.getError() != RedfishError.NOT_FOUND) {
                log.warn("[flash] {} — TaskMonitor 소멸 후 Task 최종 상태 판독 실패 : {}", target.bmcIp(), sameNumber.getMessage());
                return unreadOf(sameNumber);
            }
        }
        // TaskMonitor 의 번호는 Task 의 번호와 어긋날 수 있어 번호로 거르지 않는다.
        return latestUpdateTaskState(target, monitorPath, ANY_TASK_NUMBER);
    }

    private static final long ANY_TASK_NUMBER = Long.MIN_VALUE;

    /**
     * 읽던 경로가 사라졌을 때 Task 목록에서 번호가 가장 큰 Task 의 상태를 읽는다. 펌웨어 갱신 Task 일 때만 판정에 쓴다.
     * 그 번호가 {@code atLeast} 보다 작으면 읽던 굽기의 Task 가 아니므로 쓰지 않고 응답 없음으로 둔다.
     */
    private FlashTaskState latestUpdateTaskState(RedfishTarget target, String gonePath, long atLeast) {
        try {
            Optional<String> latest = latestMemberPath(updateService.task(target, TASK_COLLECTION_PATH))
                    .filter(path -> taskNumberOf(path) >= atLeast);
            if (latest.isEmpty()) {
                return FlashTaskState.UNREADABLE;
            }
            JsonNode task = updateService.task(target, latest.get());
            if (!isUpdateTask(task)) {
                log.warn("[flash] {} — 최신 Task 가 펌웨어 갱신이 아니다 : {}", target.bmcIp(), latest.get());
                return FlashTaskState.UNREADABLE;
            }
            log.info("[flash] {} — 읽던 경로가 사라져 컬렉션 최신 Task 로 판정 : 읽던 경로={}, task={}",
                    target.bmcIp(), gonePath, latest.get());
            return stateOf(task);
        } catch (RedfishRequestException e) {
            log.warn("[flash] {} — Task 컬렉션 판독 실패 : {}", target.bmcIp(), e.getMessage());
            return unreadOf(e);
        }
    }

    /** {@code Members[].@odata.id} 중 끝 번호가 가장 큰 경로. */
    private static Optional<String> latestMemberPath(JsonNode collection) {
        return memberPathsNewestFirst(collection).stream().filter(path -> taskNumberOf(path) >= 0).findFirst();
    }

    /** 멤버 경로를 끝 번호가 큰 것부터 늘어놓는다. 번호가 없는 경로는 맨 뒤에 둔다. */
    private static List<String> memberPathsNewestFirst(JsonNode collection) {
        return StreamSupport.stream(collection.path("Members").spliterator(), false)
                .map(member -> member.path("@odata.id").asString(""))
                .sorted(Comparator.comparingLong(RedfishSimpleUpdateProvider::taskNumberOf).reversed())
                .toList();
    }

    private static long taskNumberOf(String path) {
        java.util.regex.Matcher m = TRAILING_NUMBER.matcher(path);
        return m.find() ? Long.parseLong(m.group(1)) : -1L;
    }

    /** Task 경로가 가리키는 Task 의 번호. 번호를 읽지 못하면 어느 Task 도 같은 굽기의 것으로 보지 않는다. */
    private static long ownTaskNumber(String taskPath) {
        long number = taskNumberOf(taskPath);
        return number >= 0 ? number : Long.MAX_VALUE;
    }

    private static boolean isUpdateTask(JsonNode task) {
        return task.path("Name").asString("").contains("Update");
    }

    /** 조회 한 번에 읽는 Task 수의 상한. 이보다 많으면 읽지 않은 Task 가 굽는 중일 수 있어 '없음' 을 내지 않는다. */
    private static final int LOOKUP_MEMBER_LIMIT = 32;

    /**
     * Task 목록을 번호가 큰 것부터 읽어 진행 중인 펌웨어 갱신 Task 를 찾는다.
     * '없음' 은 목록을 끝까지 읽었고 전부 끝난 Task 일 때만 낸다. 읽지 못한 것이 하나라도 있으면 판정 불가다.
     * 멤버 하나를 읽지 못하면 그 자리에서 끝낸다. 응답 없는 BMC 가 워커를 붙잡는 시간을 요청 한 번으로 묶는다.
     */
    @Override
    public FlashTaskLookup findActiveFlashTask(RedfishTarget target) {
        try {
            JsonNode collection = updateService.task(target, TASK_COLLECTION_PATH);
            if (!collection.path("Members").isArray()) {
                return FlashTaskLookup.undetermined();
            }
            List<String> members = memberPathsNewestFirst(collection);
            boolean allFinished = members.size() <= LOOKUP_MEMBER_LIMIT && !collection.has("Members@odata.nextLink");
            for (String memberPath : members.subList(0, Math.min(members.size(), LOOKUP_MEMBER_LIMIT))) {
                JsonNode task = updateService.task(target, memberPath);
                TaskActivity activity = TaskActivity.of(task.path("TaskState").asString(""));
                if (activity == TaskActivity.ACTIVE && isUpdateTask(task)) {
                    return FlashTaskLookup.found(task.path("@odata.id").asString(memberPath));
                }
                allFinished &= activity == TaskActivity.FINISHED;
            }
            return allFinished ? FlashTaskLookup.noneActive() : FlashTaskLookup.undetermined();
        } catch (RedfishRequestException e) {
            log.info("[flash] {} — 진행 중인 갱신 Task 조회 실패 : {}", target.bmcIp(), e.getMessage());
            return e.unanswered() ? FlashTaskLookup.notConnected() : FlashTaskLookup.undetermined();
        }
    }

    /** Task 하나가 지금 움직이는 중인가. 목록에 없는 상태 값은 모르는 것으로 두어 '진행 중인 Task 없음' 의 근거로 쓰지 않는다. */
    private enum TaskActivity {
        ACTIVE("New", "Starting", "Running", "Pending"),
        FINISHED("Completed", "Exception", "Killed", "Cancelled"),
        UNKNOWN;

        private final Set<String> taskStates;

        TaskActivity(String... taskStates) {
            this.taskStates = Set.of(taskStates);
        }

        static TaskActivity of(String taskState) {
            return java.util.Arrays.stream(values())
                    .filter(activity -> activity.taskStates.contains(taskState))
                    .findFirst().orElse(UNKNOWN);
        }
    }

    private FlashTaskState stateOf(JsonNode task) {
        String state = task.path("TaskState").asString("");
        return switch (state) {
            case "Completed" -> FlashTaskState.COMPLETED;
            // Exception 은 이중적이다(2026-08-25 실기) — 실패 증거(TaskStatus Warning/Critical ·
            // FirmwareUpdateFailed 메시지)가 있으면 실패, 없으면 BMC flash 중 재기동으로 추적이 끊긴
            // 잔재다(실제로는 굽힘). 후자는 축을 닫고 최종 성패를 VerifyFlashStep 의 버전 대조에 맡긴다.
            case "Exception" -> hasFailureEvidence(task) ? FlashTaskState.FAILED : FlashTaskState.COMPLETED;
            case "Killed", "Cancelled" -> FlashTaskState.FAILED;
            // New · Running · Starting 등 진행 계열은 전부 아직 굽는 중이다.
            default -> FlashTaskState.RUNNING;
        };
    }

    private boolean hasFailureEvidence(JsonNode task) {
        String status = task.path("TaskStatus").asString("");
        if (!status.isEmpty() && !"OK".equals(status)) {
            return true;
        }
        for (JsonNode message : task.path("Messages")) {
            if (message.path("MessageId").asString("").contains("FirmwareUpdateFailed")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<String> readVersion(RedfishTarget target, FirmwareAxis axis) {
        try {
            String version = switch (axis.getVersionSource()) {
                case FIRMWARE_INVENTORY -> updateService.firmwareInventory(target, axis.getInventoryMember())
                        .path("Version").asString("");
                case MANAGER -> updateService.manager(target).path("FirmwareVersion").asString("");
            };
            return version.isBlank() ? Optional.empty() : Optional.of(version);
        } catch (RedfishRequestException e) {
            return Optional.empty();
        }
    }

    private static String boardSerialOf(JsonNode chassis) {
        return chassis.path(OEM_NODE).path(OEM_VENDOR_NODE).path(OEM_SERIAL_FIELD).asString(null);
    }
}
