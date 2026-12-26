package com.example.serverprovision.execution.collection.service;

import static com.example.serverprovision.support.BiosCollectionFixtures.needsReview;
import com.example.serverprovision.execution.collection.enums.BiosCollectionEntry;
import com.example.serverprovision.execution.collection.entity.BiosCollection;
import com.example.serverprovision.execution.collection.enums.BiosCollectionFailure;
import com.example.serverprovision.execution.collection.enums.BiosCollectionStage;
import com.example.serverprovision.execution.collection.exception.BiosCollectionForbiddenException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotFoundException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotRetryableException;
import com.example.serverprovision.execution.collection.exception.BiosCollectionNotStartableException;
import com.example.serverprovision.execution.collection.repository.BiosCollectionRepository;
import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.event.GuestServerChangedEvent;
import com.example.serverprovision.execution.exception.GuestServerNotFoundException;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.global.exception.SaveFailedException;
import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.exception.BiosNotFoundException;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosCollectionFixtures.ADMIN_NAME;
import static com.example.serverprovision.support.BiosCollectionFixtures.T0;
import static com.example.serverprovision.support.BiosCollectionFixtures.awaitingReturn;
import static com.example.serverprovision.support.BiosCollectionFixtures.board;
import static com.example.serverprovision.support.BiosCollectionFixtures.firmware;
import static com.example.serverprovision.support.BiosCollectionFixtures.flashing;
import static com.example.serverprovision.support.BiosCollectionFixtures.server;
import static com.example.serverprovision.support.IntegrityViolationFixtures.violation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** 수집의 시작과 재시도. 거절은 등급이면 403, 상태이면 409, 없는 것이면 404 로 나간다. */
class BiosCollectionCommandServiceTest {

    private static final Set<Role> ADMIN = Set.of(Role.ADMIN, Role.USER);
    private static final Set<Role> USER = Set.of(Role.USER);

    private final BiosCollectionRepository collectionRepository = mock(BiosCollectionRepository.class);
    private final GuestServerRepository guestServerRepository = mock(GuestServerRepository.class);
    private final BiosRepository biosRepository = mock(BiosRepository.class);
    private final BiosCollectionEligibility eligibility = mock(BiosCollectionEligibility.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final Clock clock = Clock.fixed(T0.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault());
    private final BiosCollectionCommandService service = new BiosCollectionCommandService(collectionRepository,
            guestServerRepository, biosRepository, eligibility, events, clock);

    private final GuestServer server = server();
    private final BoardBIOS bios = firmware(board());

    @BeforeEach
    void startable() {
        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(biosRepository.findById(47L)).willReturn(Optional.of(bios));
        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firmwareBlock(eq(server), eq(bios), any())).willReturn(Optional.empty());
        given(eligibility.offeredOn(server)).willReturn(true);
        given(collectionRepository.saveAndFlush(any(BiosCollection.class))).willAnswer(call -> {
            BiosCollection saved = call.getArgument(0);
            if (saved.getId() == null) {
                ReflectionTestUtils.setField(saved, "id", 1L);
            }
            return saved;
        });
    }

    @Test
    @DisplayName("시작: 요청으로 저장하고 서버 변경을 알린다. 실행한 사람과 시각을 남긴다")
    void start() {
        Long id = service.start(server.getId(), 47L, ADMIN, ADMIN_NAME);

        ArgumentCaptor<BiosCollection> saved = ArgumentCaptor.forClass(BiosCollection.class);
        verify(collectionRepository).saveAndFlush(saved.capture());
        assertThat(id).isEqualTo(1L);
        assertThat(saved.getValue().getStage()).isEqualTo(BiosCollectionStage.REQUESTED);
        assertThat(saved.getValue().getRequestedBy()).isEqualTo(ADMIN_NAME);
        assertThat(saved.getValue().getStartedAt()).isEqualTo(T0);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("시작 거절: 사용자 등급은 403 이다. 서버와 펌웨어를 찾기도 전에 거절한다")
    void start_forbidden() {
        assertThatThrownBy(() -> service.start(server.getId(), 47L, USER, "lee.user"))
                .isInstanceOf(BiosCollectionForbiddenException.class)
                .hasMessage("BIOS 자료 수집은 관리자만 할 수 있습니다.");

        verify(guestServerRepository, never()).findById(any());
        verify(collectionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("시작 거절: 없는 서버와 없는 펌웨어는 404 다")
    void start_notFound() {
        given(guestServerRepository.findById(server.getId())).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.start(server.getId(), 47L, ADMIN, ADMIN_NAME))
                .isInstanceOf(GuestServerNotFoundException.class);

        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(biosRepository.findById(99L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.start(server.getId(), 99L, ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosNotFoundException.class);
    }

    @Test
    @DisplayName("시작 거절: 서버의 사유가 있으면 첫 사유로 409, 펌웨어의 사유가 있으면 그 사유로 409 다")
    void start_notStartable() {
        given(eligibility.firstServerBlock(server)).willReturn(Optional.of("진단 수집이 끝나지 않았습니다."));
        assertThatThrownBy(() -> service.start(server.getId(), 47L, ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosCollectionNotStartableException.class).hasMessage("진단 수집이 끝나지 않았습니다.");

        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW))
                .willReturn(Optional.of("비활성인 펌웨어입니다."));
        assertThatThrownBy(() -> service.start(server.getId(), 47L, ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosCollectionNotStartableException.class).hasMessage("비활성인 펌웨어입니다.");

        verify(collectionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("시작 거절: 동시에 온 다른 요청이 먼저 저장돼 유일 색인이 거절하면 진행 중의 사유로 409 다")
    void start_concurrentDuplicate() {
        given(collectionRepository.saveAndFlush(any(BiosCollection.class)))
                .willThrow(violation(ConstraintKind.UNIQUE));

        assertThatThrownBy(() -> service.start(server.getId(), 47L, ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosCollectionNotStartableException.class)
                .hasMessage("BIOS 자료 수집이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.");
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("시작 실패(HF75): 중복이 아닌 무결성 오류는 진행 중이라고 말하지 않고 시작하지 못했다고 낸다")
    void start_otherViolation() {
        given(collectionRepository.saveAndFlush(any(BiosCollection.class))).willThrow(violation(ConstraintKind.FOREIGN_KEY));

        assertThatThrownBy(() -> service.start(server.getId(), 47L, ADMIN, ADMIN_NAME))
                .isInstanceOf(SaveFailedException.class)
                .hasMessage("BIOS 자료 수집을 시작하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.");
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("재시도: 재시도할 수 있는 실패를 굽기 완료로 다시 열고 서버 변경을 알린다")
    void retry() {
        BiosCollection failed = retryableFailure(7L);

        service.retry(server.getId(), 7L, ADMIN);

        assertThat(failed.isRunning()).isTrue();
        assertThat(failed.getStage()).isEqualTo(BiosCollectionStage.FLASHED);
        assertThat(failed.getWaitSince()).isEqualTo(T0);
        verify(collectionRepository).saveAndFlush(failed);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("재시도 실패: 중복이 아닌 무결성 오류는 재시도하지 못했다고 내고 변경을 알리지 않는다")
    void retry_otherViolation() {
        retryableFailure(7L);
        given(collectionRepository.saveAndFlush(any(BiosCollection.class))).willThrow(violation(ConstraintKind.CHECK));

        assertThatThrownBy(() -> service.retry(server.getId(), 7L, ADMIN))
                .isInstanceOf(SaveFailedException.class)
                .hasMessage("BIOS 자료 수집을 재시도하지 못했습니다. 다시 시도해도 같으면 관리자가 시스템 로그를 확인해야 합니다.");
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("재시도 거절: 사용자 등급은 403, 그 서버에 없는 기록은 404 다")
    void retry_forbiddenAndNotFound() {
        assertThatThrownBy(() -> service.retry(server.getId(), 7L, USER))
                .isInstanceOf(BiosCollectionForbiddenException.class);

        given(collectionRepository.findByIdAndGuestServer_Id(7L, server.getId())).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.retry(server.getId(), 7L, ADMIN))
                .isInstanceOf(BiosCollectionNotFoundException.class);
    }

    @Test
    @DisplayName("재시도 거절: 진행 중인 수집과 잠긴 실패는 409 다")
    void retry_notRetryable() {
        BiosCollection running = flashing(server, bios);
        given(collectionRepository.findByIdAndGuestServer_Id(7L, server.getId())).willReturn(Optional.of(running));
        assertThatThrownBy(() -> service.retry(server.getId(), 7L, ADMIN))
                .isInstanceOf(BiosCollectionNotRetryableException.class)
                .hasMessage("재시도할 수 없는 BIOS 자료 수집입니다.");

        BiosCollection locked = flashing(server, bios);
        locked.fail(BiosCollectionFailure.FLASH_UNSETTLED, null, T0);
        given(collectionRepository.findByIdAndGuestServer_Id(8L, server.getId())).willReturn(Optional.of(locked));
        assertThatThrownBy(() -> service.retry(server.getId(), 8L, ADMIN))
                .isInstanceOf(BiosCollectionNotRetryableException.class);
    }

    @Test
    @DisplayName("재시도 거절: 그 뒤에 개시한 서버는 그 사유로 409 다")
    void retry_serverStartedSince() {
        retryableFailure(7L);
        given(eligibility.offeredOn(server)).willReturn(false);
        given(eligibility.serverBlocks(server))
                .willReturn(List.of("프로비저닝을 개시한 서버에서는 BIOS 자료 수집을 할 수 없습니다."));

        assertThatThrownBy(() -> service.retry(server.getId(), 7L, ADMIN))
                .isInstanceOf(BiosCollectionNotRetryableException.class)
                .hasMessage("프로비저닝을 개시한 서버에서는 BIOS 자료 수집을 할 수 없습니다.");
    }

    @Test
    @DisplayName("재시도 거절: 그 서버에 더 최근의 수집이 있으면 409 다")
    void retry_superseded() {
        retryableFailure(7L);
        BiosCollection newer = flashing(server, bios);
        ReflectionTestUtils.setField(newer, "id", 8L);
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.of(newer));

        assertThatThrownBy(() -> service.retry(server.getId(), 7L, ADMIN))
                .isInstanceOf(BiosCollectionNotRetryableException.class)
                .hasMessage("이 서버에 더 최근의 BIOS 자료 수집이 있어 재시도할 수 없습니다.");
    }

    @Test
    @DisplayName("재시도: '확인 필요' 로 닫힌 수집을 버전 확인 완료로 다시 연다. 굽기부터 다시 하지 않는다")
    void retry_needsReview() {
        BiosCollection review = needsReview(server, bios);
        ReflectionTestUtils.setField(review, "id", 7L);
        given(collectionRepository.findByIdAndGuestServer_Id(7L, server.getId())).willReturn(Optional.of(review));
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.of(review));

        service.retry(server.getId(), 7L, ADMIN);

        assertThat(review.isRunning()).isTrue();
        assertThat(review.getStage()).isEqualTo(BiosCollectionStage.VERIFIED);
        assertThat(review.getFailureDetail()).isNull();
        assertThat(review.getRetryCount()).isEqualTo(1);
        assertThat(review.getActiveBiosId()).isEqualTo(47L);
        verify(collectionRepository).saveAndFlush(review);
    }

    @Test
    @DisplayName("펌웨어 칸에서 시작: 주소의 메인보드와 펌웨어로 찾고, 펌웨어 칸의 승인 규칙으로 판정해 연다")
    void startFromFirmware() {
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));

        Long id = service.startFromFirmware(5L, 47L, server.getId(), ADMIN, ADMIN_NAME);

        assertThat(id).isEqualTo(1L);
        verify(eligibility).firmwareBlock(server, bios, BiosCollectionEntry.FIRMWARE_PANEL);
        verify(eligibility, never()).firmwareBlock(server, bios, BiosCollectionEntry.SERVER_OVERVIEW);
        verify(events).publishEvent(new GuestServerChangedEvent(server.getId()));
    }

    @Test
    @DisplayName("펌웨어 칸에서 시작 거절: 사용자 등급은 403, 없는 서버는 404, 메인보드와 펌웨어가 짝이 아니면 404 다")
    void startFromFirmware_forbiddenAndNotFound() {
        assertThatThrownBy(() -> service.startFromFirmware(5L, 47L, server.getId(), USER, "lee.user"))
                .isInstanceOf(BiosCollectionForbiddenException.class);

        given(guestServerRepository.findById(server.getId())).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.startFromFirmware(5L, 47L, server.getId(), ADMIN, ADMIN_NAME))
                .isInstanceOf(GuestServerNotFoundException.class);

        given(guestServerRepository.findById(server.getId())).willReturn(Optional.of(server));
        given(biosRepository.findByIdAndBoardModel_Id(47L, 9L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.startFromFirmware(9L, 47L, server.getId(), ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosNotFoundException.class);
        verify(collectionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("펌웨어 칸에서 시작 거절: 서버의 사유와 펌웨어의 사유는 409 다")
    void startFromFirmware_notStartable() {
        given(biosRepository.findByIdAndBoardModel_Id(47L, 5L)).willReturn(Optional.of(bios));
        given(eligibility.firstServerBlock(server)).willReturn(Optional.of("진단 수집이 끝나지 않았습니다."));
        assertThatThrownBy(() -> service.startFromFirmware(5L, 47L, server.getId(), ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosCollectionNotStartableException.class).hasMessage("진단 수집이 끝나지 않았습니다.");

        given(eligibility.firstServerBlock(server)).willReturn(Optional.empty());
        given(eligibility.firmwareBlock(server, bios, BiosCollectionEntry.FIRMWARE_PANEL))
                .willReturn(Optional.of(BiosCollectionGuard.FIRMWARE_IN_USE));
        assertThatThrownBy(() -> service.startFromFirmware(5L, 47L, server.getId(), ADMIN, ADMIN_NAME))
                .isInstanceOf(BiosCollectionNotStartableException.class).hasMessage(BiosCollectionGuard.FIRMWARE_IN_USE);
        verify(collectionRepository, never()).saveAndFlush(any());
    }

    private BiosCollection retryableFailure(Long id) {
        BiosCollection failed = awaitingReturn(server, bios);
        failed.fail(BiosCollectionFailure.RETURN_TIMEOUT, null, T0.plusMinutes(25));
        ReflectionTestUtils.setField(failed, "id", id);
        given(collectionRepository.findByIdAndGuestServer_Id(id, server.getId())).willReturn(Optional.of(failed));
        given(collectionRepository.findFirstByGuestServer_IdOrderByIdDesc(server.getId())).willReturn(Optional.of(failed));
        return failed;
    }
}
