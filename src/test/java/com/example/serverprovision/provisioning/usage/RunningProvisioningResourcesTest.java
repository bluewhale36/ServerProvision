package com.example.serverprovision.provisioning.usage;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.entity.GuestServerDetail;
import com.example.serverprovision.execution.entity.ProvisioningHistory;
import com.example.serverprovision.execution.enums.ProvisioningPhaseStep;
import com.example.serverprovision.execution.enums.ProvisioningStatus;
import com.example.serverprovision.execution.repository.GuestServerDetailRepository;
import com.example.serverprovision.execution.repository.ProvisioningHistoryRepository;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.ResourceKey;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.assignment.entity.SettingAssignmentSnapshot;
import com.example.serverprovision.provisioning.assignment.service.FirmwareResolver;
import com.example.serverprovision.provisioning.assignment.service.LiveAssignmentReader;
import com.example.serverprovision.provisioning.assignment.vo.LiveAssignment;
import com.example.serverprovision.provisioning.setting.dto.request.BasicUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** HF74 — 휴지통 이동을 막을 자원의 범위. 진행 중인 서버의 계획에 든 것만 고른다. */
class RunningProvisioningResourcesTest {

	private static final long BOARD = 6L;
	private static final ResourceKey ISO = new ResourceKey(ResourceType.OS_ISO, 1L);
	private static final ResourceKey F31 = new ResourceKey(ResourceType.BIOS_BUNDLE, 31L);
	private static final ResourceKey F32 = new ResourceKey(ResourceType.BIOS_BUNDLE, 32L);
	private static final ResourceKey BMC = new ResourceKey(ResourceType.BMC_FIRMWARE, 5L);

	private final LiveAssignmentReader liveAssignments = mock(LiveAssignmentReader.class);
	private final ReferencedResourceReader references = mock(ReferencedResourceReader.class);
	private final FirmwareResolver resolver = mock(FirmwareResolver.class);
	private final GuestServerDetailRepository details = mock(GuestServerDetailRepository.class);
	private final ProvisioningHistoryRepository history = mock(ProvisioningHistoryRepository.class);
	private final RunningProvisioningResources running =
			new RunningProvisioningResources(liveAssignments, references, resolver, details, history);

	private final UUID guestId = UUID.randomUUID();
	private final SettingAssignmentSnapshot assignment = mock(SettingAssignmentSnapshot.class);
	private final BasicUpdateRequest firmwareStep = mock(BasicUpdateRequest.class);

	@BeforeEach
	void setUp() {
		GuestServer guest = mock(GuestServer.class);
		given(guest.getId()).willReturn(guestId);
		given(assignment.getGuestServer()).willReturn(guest);
		given(assignment.processRequestOf(BasicUpdateRequest.class)).willReturn(Optional.of(firmwareStep));
		given(references.of(assignment)).willAnswer(call -> Stream.of(ISO));
		GuestServerDetail detail = mock(GuestServerDetail.class);
		given(detail.getBoardModel()).willReturn(BoardModel.builder().id(BOARD).build());
		given(details.findByServerIdWithBoardModel(guestId)).willReturn(Optional.of(detail));
		given(history.findAllByServerIdOrderByStartedAt(guestId)).willReturn(List.of());
	}

	private void live(boolean isRunning) {
		given(liveAssignments.all()).willReturn(List.of(new LiveAssignment(assignment, isRunning)));
	}

	private void latestIs(ResourceKey... picks) {
		given(firmwareStep.picksLatest()).willReturn(true);
		given(resolver.latestPicksOf(firmwareStep, BOARD)).willReturn(Set.of(picks));
	}

	private void biosFlash(ProvisioningStatus status, long firmwareId) {
		ProvisioningHistory row = mock(ProvisioningHistory.class);
		given(row.isFlashRecord()).willReturn(true);
		given(row.getStepCode()).willReturn(ProvisioningPhaseStep.BIOS_UPDATING);
		given(row.getStatus()).willReturn(status);
		given(row.flashFirmwareId()).willReturn(firmwareId);
		given(history.findAllByServerIdOrderByStartedAt(guestId)).willReturn(List.of(row));
	}

	@Test
	@DisplayName("진행 중인 서버의 할당이 지목한 자원을 싣는다. 버전을 지정한 할당이면 최신을 묻지 않는다")
	void referencedByRunningServer() {
		live(true);

		assertThat(running.current().keys()).containsExactly(ISO);
		verifyNoInteractions(resolver);
	}

	@Test
	@DisplayName("개시 전이거나 실패한 서버의 자원은 싣지 않는다")
	void notRunning() {
		live(false);

		assertThat(running.current().keys()).isEmpty();
	}

	@Test
	@DisplayName("최신을 고른 할당이 아직 굽지 않았으면 지금의 최신을 싣는다")
	void latestNotFlashedYet() {
		live(true);
		latestIs(F31, BMC);

		assertThat(running.current().keys()).containsExactlyInAnyOrder(ISO, F31, BMC);
	}

	@Test
	@DisplayName("굽는 중이거나 구웠으면 그 펌웨어를 싣고, 그 뒤에 최신이 된 펌웨어는 싣지 않는다. 아직 굽지 않은 쪽은 지금의 최신이다")
	void flashedFirmwareWinsOverNewLatest() {
		live(true);
		latestIs(F32, BMC);

		for (ProvisioningStatus status : List.of(ProvisioningStatus.RUNNING, ProvisioningStatus.SUCCEEDED)) {
			biosFlash(status, 31L);
			assertThat(running.current().keys()).containsExactlyInAnyOrder(ISO, F31, BMC);
		}
	}

	@Test
	@DisplayName("실패로 닫힌 굽기는 재시도가 다시 고르므로 지금의 최신을 싣는다")
	void failedFlashPicksAgain() {
		live(true);
		latestIs(F32);
		biosFlash(ProvisioningStatus.FAILED, 31L);

		assertThat(running.current().keys()).containsExactlyInAnyOrder(ISO, F32);
	}
}
