package com.example.serverprovision.management.os.service.metadata;

import com.example.serverprovision.global.exception.TypedNameMismatchException;
import com.example.serverprovision.global.trash.TrashLifecycleService;
import com.example.serverprovision.management.os.entity.OSMetadata;
import com.example.serverprovision.management.os.enums.OSName;
import com.example.serverprovision.management.os.exception.DuplicateOSMetadataException;
import com.example.serverprovision.management.os.exception.IllegalOSMetadataStateException;
import com.example.serverprovision.management.os.exception.OSMetadataNotFoundException;
import com.example.serverprovision.management.os.repository.OSMetadataRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * R1-3 — OSMetadataLifecycleService 단위 테스트.
 *
 * <p>cascade 동작의 동치성 (자식 ISO 까지 같은 lifecycle 적용) 은 {@code OSMetadataCascadeTest} 가 담당.
 * 본 test 는 lifecycle service 자체의 분기 / 예외 / default 메서드 위임을 검증한다.</p>
 */
@ExtendWith(MockitoExtension.class)
class OSMetadataLifecycleServiceTest {

	@Mock OSMetadataRepository osMetadataRepository;
	@Mock TrashLifecycleService trashLifecycleService;
	@Mock com.example.serverprovision.global.lifecycle.LifecycleVersionLock versionLock;
	@Mock com.example.serverprovision.management.os.service.iso.IsoLifecycleService isoLifecycleService;

	// R7-2 — purgeWithTypedNameCheck 가 의존성 0 인 static TypedNameGuard 를 직접 호출하므로
	// TypedNameVerifier 빈 주입/mock 이 사라졌다. typed-name 일치/불일치는 entity 의 displayName() 으로 결정.
	@Mock com.example.serverprovision.global.lifecycle.RunningResourceProbe runningResources;

	@org.junit.jupiter.api.BeforeEach
	void nothingIsRunning() {
		org.mockito.Mockito.lenient().when(runningResources.current()).thenReturn(new com.example.serverprovision.global.lifecycle.RunningResources(java.util.Set.of()));
	}

	@Mock com.example.serverprovision.management.os.repository.ISORepository isoRepository;
	@InjectMocks OSMetadataLifecycleService osMetadataLifecycleService;

	// ==== restore default 위임 =========================================

	@Test
	@DisplayName("restore(Long) default : 단순 restore 는 interface default 가 restore(id, false) 로 위임 — cascade 없음")
	void restoreDefault_delegatesToCascadeFalse() {
		OSMetadata image = OSMetadata.builder()
				.id(1L).osName(OSName.ROCKY_LINUX).osVersion("9.6")
				.isEnabled(false).isDeprecated(false).isDeleted(true).build();
		given(osMetadataRepository.findByIdAndIsDeletedTrue(1L)).willReturn(Optional.of(image));

		// interface default 호출 — abstract restore(Long, boolean) 가 실행되고 cascade=false 로 처리됨.
		osMetadataLifecycleService.restore(1L);

		assertThat(image.isDeleted()).isFalse();
		// cascade=false 였으므로 자식 ISO restoreISO 호출 없음.
		verify(isoLifecycleService, never()).restore(any());
	}

	// ==== restore — duplicate 충돌 =====================================

	@Test
	@DisplayName("restore(409) : 같은 (osName, osVersion) 활성 자원이 있으면 DuplicateOSMetadataException 으로 거절")
	void restore_whenActiveConflict_throwsDuplicate() {
		OSMetadata image = OSMetadata.builder()
				.id(1L).osName(OSName.ROCKY_LINUX).osVersion("9.6")
				.isEnabled(false).isDeprecated(false).isDeleted(true).build();
		given(osMetadataRepository.findByIdAndIsDeletedTrue(1L)).willReturn(Optional.of(image));
		given(osMetadataRepository.existsByOsNameAndOsVersionAndIsDeletedFalse(OSName.ROCKY_LINUX, "9.6"))
				.willReturn(true);

		assertThatThrownBy(() -> osMetadataLifecycleService.restore(1L, false))
				.isInstanceOf(DuplicateOSMetadataException.class);
		// entity 변경 안 됨 — duplicate 검사 fail 후 restore() 호출 전.
		assertThat(image.isDeleted()).isTrue();
	}

	// ==== softDelete — 진행 중인 프로비저닝이 쓰는 ISO (HF74) ==============

	@Test
	@DisplayName("softDelete(409) : 함께 옮겨질 ISO 를 진행 중인 프로비저닝이 쓰면 아무것도 옮기지 않고 거절한다. 화면의 사유와 같은 문장이다")
	void softDelete_whileIsoRunning_rejected() {
		OSMetadata parent = OSMetadata.builder().id(3L).build();
		given(runningResources.current()).willReturn(new com.example.serverprovision.global.lifecycle.RunningResources(java.util.Set.of(new com.example.serverprovision.global.trash.ResourceKey(com.example.serverprovision.global.marker.ResourceType.OS_ISO, 10L), new com.example.serverprovision.global.trash.ResourceKey(com.example.serverprovision.global.marker.ResourceType.OS_ISO, 11L))));
		given(isoRepository.findAllById(java.util.Set.of(10L, 11L))).willReturn(java.util.List.of(
				com.example.serverprovision.management.os.entity.ISO.builder().id(10L).osMetadata(parent).build(),
				com.example.serverprovision.management.os.entity.ISO.builder().id(11L).osMetadata(OSMetadata.builder().id(4L).build()).isDeleted(true).build()));
		String reason = "이 OS 버전의 ISO 를 쓰는 프로비저닝이 진행 중입니다. 끝난 뒤 다시 시도해야 합니다.";

		assertThat(osMetadataLifecycleService.softDeleteBlockReasons(java.util.List.of(3L, 4L)))
				.containsExactly(java.util.Map.entry(3L, reason));
		assertThatThrownBy(() -> osMetadataLifecycleService.softDelete(3L))
				.isInstanceOf(com.example.serverprovision.global.lifecycle.exception.ResourceInUseException.class).hasMessage(reason);
		verify(trashLifecycleService, never()).softDeleteToTrash(any());
	}

	// ==== softDelete — 활성 자원 부재 ===================================

	@Test
	@DisplayName("softDelete(404) : 존재하지 않는 활성 자원 id → OSMetadataNotFoundException")
	void softDelete_whenNotFound_throws() {
		given(osMetadataRepository.findByIdAndIsDeletedFalse(99L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> osMetadataLifecycleService.softDelete(99L))
				.isInstanceOf(OSMetadataNotFoundException.class);
		verify(trashLifecycleService, never()).softDeleteToTrash(any());
	}

	// ==== purge — soft-deleted 상태 검증 ===============================

	@Test
	@DisplayName("purge(happy) : soft-deleted 자원 → row 영구 삭제 + 자식 sidecar 정리 위임")
	void purge_whenSoftDeleted_deletesEntity() {
		OSMetadata image = OSMetadata.builder()
				.id(1L).osName(OSName.ROCKY_LINUX).osVersion("9.6")
				.isEnabled(false).isDeprecated(false).isDeleted(true).build();
		given(osMetadataRepository.findByIdAndIsDeletedTrue(1L)).willReturn(Optional.of(image));

		osMetadataLifecycleService.purge(1L);

		verify(osMetadataRepository).delete(image);
		// 자식 ISO 0 — cleanupIsoArtifacts 호출 없음 (image.getIsos() 가 빈 리스트)
		verify(isoLifecycleService, never()).cleanupArtifacts(any());
	}

	@Test
	@DisplayName("purge(fail) : 활성 자원에 purge → IllegalOSMetadataStateException")
	void purge_whenActive_throws() {
		given(osMetadataRepository.findByIdAndIsDeletedTrue(1L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> osMetadataLifecycleService.purge(1L))
				.isInstanceOf(IllegalOSMetadataStateException.class);
		verify(osMetadataRepository, never()).delete(any());
	}

	// ==== purgeWithTypedNameCheck =====================================

}
