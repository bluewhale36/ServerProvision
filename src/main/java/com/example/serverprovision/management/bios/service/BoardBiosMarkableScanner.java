package com.example.serverprovision.management.bios.service;

import com.example.serverprovision.global.marker.Markable;
import com.example.serverprovision.global.marker.MarkableScanner;
import com.example.serverprovision.global.marker.ResourceType;
import com.example.serverprovision.global.trash.GhostEvaluator;
import com.example.serverprovision.global.trash.exception.GhostClearTargetNotGhostException;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * BIOS_BUNDLE 도메인 어댑터. {@link BoardBIOS} 엔티티를 {@code MarkableScanner} SPI 로 노출한다.
 * <p>BIOS 는 디렉토리 자원(IN_TREE) 이라 {@code recomputeManifestHash} 는 트리 전체 SHA-256 — 내용 변조 시 다른 hash.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BoardBiosMarkableScanner implements MarkableScanner {

	private final BiosRepository biosRepository;
	private final BundleManifestService bundleManifestService;
	private final BiosLifecycleService biosLifecycleService;
	private final BiosPurgeGuard purgeGuard;

	@Override
	public ResourceType supportedType() {
		return ResourceType.BIOS_BUNDLE;
	}

	@Override
	@Transactional(readOnly = true)
	public List<Markable> findActiveMarkables() {
		return biosRepository.findAllByIsDeletedFalse().stream()
				.<Markable>map(b -> b)
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Markable> findActiveMarkableById(Long resourceId) {
		return biosRepository.findById(resourceId)
				.filter(b -> !b.isDeleted())
				.map(b -> b);
	}

	@Override
	@Transactional
	public void applyDriftedPath(Long resourceId, Path newPath) {
		BoardBIOS bios = biosRepository.findById(resourceId)
				.orElseThrow(() -> new IllegalStateException("BIOS not found for drift apply : " + resourceId));
		bios.updateTreeRootPath(newPath.toString());
		log.info("[reconciliation] BIOS treeRootPath 갱신. biosId={}, newPath={}", resourceId, newPath);
	}

	@Override
	public Optional<String> recomputeManifestHash(Markable markable) {
		Path treeRoot = markable.getResourcePath();
		try {
			return Optional.of(bundleManifestService.compute(treeRoot).manifestHash());
		} catch (RuntimeException e) {
			log.warn(
					"[reconciliation] BIOS manifestHash 재계산 실패. biosId={}, path={}, msg={}",
					markable.getResourceId(), treeRoot, e.getMessage()
			);
			return Optional.empty();
		}
	}

	// ---- MK3 — Trash SPI ---------------------------------------------

	@Override
	@Transactional(readOnly = true)
	public List<Markable> findTrashed() {
		return biosRepository.findByIsDeletedTrueOrderByTrashedAtDesc().stream().<Markable>map(b -> b).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Markable> findTrashedById(Long resourceId) {
		return biosRepository.findById(resourceId).filter(BoardBIOS::isDeleted).<Markable>map(b -> b);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Markable> findTrashedBefore(java.time.Instant threshold) {
		return biosRepository.findByIsDeletedTrueAndTrashedAtBefore(threshold).stream().<Markable>map(b -> b).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<Markable> findTrashedBetween(java.time.Instant start, java.time.Instant end) {
		return biosRepository.findByIsDeletedTrueAndTrashedAtBetween(start, end).stream().<Markable>map(b -> b).toList();
	}

	@Override
	public boolean supportsTrashTtlExtension() {
		return true;   // HF4-1 — 파일 자원은 보존기간 연장 지원 (UI 버튼 활성 + 서버 가드 통과의 공유 SSOT)
	}

	@Override
	@Transactional
	public void extendTrashTtl(Long resourceId, int days) {
		BoardBIOS bios = biosRepository.findById(resourceId)
				.orElseThrow(() -> new IllegalStateException("BIOS not found for TTL extend: " + resourceId));
		// HF4-1 — 재기준(markTrashed 재호출) 대신 가산 : trashed_at 불변, 만료일만 +days.
		bios.extendTrashTtl(days);
	}

	@Override
	public void restoreFromTrash(Long resourceId) {
		biosLifecycleService.restore(resourceId);
	}

	@Override
	public void purgeFromTrash(Long resourceId) {
		biosLifecycleService.purge(resourceId);
	}

	/** 휴지통의 [영구 삭제] 와 유령 기록 [정리] 를 먼저 막는 사유. 서버 가드와 같은 판정이다. */
	@Override
	public String purgeBlockReason(Long resourceId) {
		return purgeGuard.reasonFor(resourceId);
	}

	// ---- MK3-1 — Ghost SPI -------------------------------------------

	@Override
	@Transactional(readOnly = true)
	public boolean isGhost(Long resourceId) {
		return biosRepository.findById(resourceId).map(GhostEvaluator::isGhost).orElse(false);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Markable> findGhostMarkables() {
		return biosRepository.findByIsDeletedTrueAndTrashedPathIsNull().stream()
				.filter(GhostEvaluator::isGhost)
				.<Markable>map(b -> b)
				.toList();
	}

	@Override
	@Transactional
	public void applyGhostClear(Long resourceId) {
		BoardBIOS bios = biosRepository.findById(resourceId)
				.orElseThrow(() -> new IllegalStateException("BIOS not found for ghost clear: " + resourceId));
		if (!GhostEvaluator.isGhost(bios)) {
			throw new GhostClearTargetNotGhostException(supportedType().name() + "#" + resourceId);
		}
		purgeGuard.assertPurgeable(resourceId);
		biosRepository.delete(bios);
		log.info("[ghost] BIOS row 정리. biosId={}", resourceId);
	}

	@Override
	@Transactional
	public void applyForcedClear(Long resourceId) {
		// MK3-2 (DCM3-2.5) — 사용자 명시 "강제 정리". lifecycle / FS 검증 없이 row hard-delete.
		BoardBIOS bios = biosRepository.findById(resourceId)
				.orElseThrow(() -> new IllegalStateException("BIOS not found for forced clear: " + resourceId));
		// 강제 정리도 행을 지운다. 템플릿이 쓰는 펌웨어는 여기서도 같은 사유로 거절한다
		purgeGuard.assertPurgeable(resourceId);
		biosRepository.delete(bios);
		log.info("[forced-clear] BIOS row 정리. biosId={}", resourceId);
	}
}
