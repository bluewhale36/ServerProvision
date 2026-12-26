package com.example.serverprovision.global.exception;


import com.example.serverprovision.global.security.springsecurity.controller.CurrentUserModelAdvice;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * SSR (Thymeleaf) 흐름 전용 예외 핸들러. {@code Accept: text/html} 요청에 대해
 * {@code error.html} 뷰를 렌더해 사용자에게 친화적인 에러 페이지를 제공한다.
 *
 * <p>Content negotiation 핵심 :</p>
 * <ul>
 *   <li>모든 핸들러가 {@code produces = MediaType.TEXT_HTML_VALUE} — Spring 의
 *       {@code ExceptionHandlerExceptionResolver} 가 요청의 Accept 헤더를 보고
 *       {@link ApiExceptionHandler} 의 JSON 핸들러와 본 advice 의 HTML 핸들러 중 하나를 선택한다.</li>
 *   <li>{@code @Order(HIGHEST_PRECEDENCE)} 는 양 advice 가 같다. <b>순서만으로는 본 advice 가 선택되지
 *       않는다</b> — advice 선택은 Accept 의 선호도(q값)를 보지 않고 등록 순서대로 "받아줄 수 있는 형식이면
 *       채택" 하므로, {@code *&#47;*} 가 섞인 실제 브라우저 헤더에서는 {@link ApiExceptionHandler} 가 먼저
 *       합격한다. 그래서 본 advice 는 오랫동안 브라우저에서 도달 불가능했다(S10 실측).
 *       {@link DocumentNavigationAcceptFilter} 가 문서 이동 요청의 Accept 를 {@code text/html} 로 좁혀
 *       주어야 비로소 본 advice 가 선택된다. 명시적 {@code Accept: application/json} XHR 은 종전대로
 *       {@link ApiExceptionHandler} 로 간다.</li>
 *   <li>HTML 만 다루므로 보안 예외 / multipart 예외 / Bean Validation 예외는 본 advice 에서 다루지 않는다 —
 *       이들은 항상 JSON 으로 응답한다 (XHR 흐름에서만 발생).</li>
 * </ul>
 *
 * <p>본 핸들러가 처리하는 예외 :</p>
 * <ul>
 *   <li>{@link NotFoundException} → 404 (HTML)</li>
 *   <li>{@link ConflictException} (FieldBoundConflict 포함) → 409 (HTML)</li>
 *   <li>{@link OptimisticLockingFailureException} → 409 (HTML)</li>
 *   <li>{@link DomainException} fallback → 500 (HTML)</li>
 * </ul>
 *
 * <p>{@link SecurityException} 은 본 advice 에서 다루지 않고 항상 {@link ApiExceptionHandler} 가 JSON 으로 응답한다.
 * (R15-1 CP5 F-2 — SSR 폼이 보안 예외를 만나던 유일한 경로(변형 표 진입점)는 서비스가 정책 판정을 필드 오류 · 도메인 400 으로
 * 옮겨 닫았다. text/html 보안 핸들러를 더하면 {@code *}{@code /*} XHR 이 HTML 로 갈라져 D4=B 불변식이 깨진다 — 시도 뒤 되돌림.)
 * 이유 : 보안 예외가 발생하는 엔드포인트군 (BIOS / BMC / OSMetadata / Subprogram 의 upload / upload-intent / browse) 은
 * 모두 {@code @ResponseBody} XHR 호출이며 클라이언트가 응답 사유를 파싱해 사용자에게 inline 노출한다. 본 advice 에
 * SSR variant 를 추가하면 {@code Accept: *}{@code /*} 매칭에서 XHR 에 HTML 가 회신되어 클라이언트 파싱이 깨진다.
 * SSR 폼이 직접 보안 예외를 만나는 경로는 현 시점에 존재하지 않는다.</p>
 *
 * <p>{@code Exception.class} 는 가로채지 않아 Spring Boot 기본 에러 페이지 흐름을 유지한다.</p>
 */
@ControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
// R1-4-1 hotfix v3 — v1 의 `HIGHEST_PRECEDENCE - 100` 은 Integer.MIN_VALUE underflow 로 사실상 LOWEST 가
// 되어 무효였고, v2 의 양수 offset 은 Accept: */* 테스트 28건 회귀를 일으켰다. v3 부터는 양 advice 모두
// HIGHEST 로 통일하고 Spring 의 ContentNegotiation 매처에 위임한다 (Accept 헤더와 produces 호환성만으로 분리).
// !!! 절대 금지 : @Order 값에 HIGHEST_PRECEDENCE +/- 산술 연산 사용 (overflow 위험).
public class WebExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(WebExceptionHandler.class);

	// R2-3 — handleNotFound/handleConflict(HTML)는 NotFoundException@404 / ConflictException@409 의 @ResponseStatus 를
	// handleDomain(아래, is4xxClientError 분기)이 흡수하므로 수렴(삭제). ChildLifecycleBlocked(6필드 로그)/OptimisticLock 유지.

	/**
	 * 부모-자식 lifecycle 가드 거절(409, SSR 채널). {@link ConflictException} 보다 구체적이라 우선 매핑.
	 * G4 — 6 필드 구조화 로그를 HTML 채널에서도 동형 방출(SSR 직접 폼 흐름의 우회 신호).
	 */
	@ExceptionHandler(value = ChildLifecycleBlockedByParentException.class, produces = MediaType.TEXT_HTML_VALUE)
	public String handleChildLifecycleBlocked(
			ChildLifecycleBlockedByParentException ex, Model model, HttpServletResponse response) {
		log.warn("[guard.childLifecycleBlocked] resource={}#{} parent={}#{} parentState={} action={} variant=html outcome=409",
				ex.getChildResourceType(), ex.getChildResourceId(),
				ex.getParentResourceType(), ex.getParentResourceId(),
				ex.getParentState(), ex.getRequestedAction());
		response.setStatus(HttpStatus.CONFLICT.value());
		populate(model, 409, ex.getMessage());
		return "error";
	}

	@ExceptionHandler(value = OptimisticLockingFailureException.class, produces = MediaType.TEXT_HTML_VALUE)
	public String handleOptimisticLock(
			OptimisticLockingFailureException ex,
			Model model, HttpServletResponse response
	) {
		log.warn("OptimisticLockingFailureException : {}", ex.getMessage());
		response.setStatus(HttpStatus.CONFLICT.value());
		populate(
				model, 409,
				"다른 작업이 같은 항목을 동시에 수정했습니다. 페이지를 새로 고친 뒤 다시 시도해야 합니다."
		);
		return "error";
	}

	@ExceptionHandler(value = DomainException.class, produces = MediaType.TEXT_HTML_VALUE)
	public String handleDomain(DomainException ex, Model model, HttpServletResponse response) {
		// @ResponseStatus 4xx 도메인 예외(TypedNameMismatch 400 등)는 그 status 로 — 기존 SSR 이 전부 500 으로 새던
		// Api 비대칭 정정. 그 외(@ResponseStatus 없는 storage/IO)는 작업 완료 불가 5xx ERROR+stack.
		ResponseStatus rs = AnnotationUtils.findAnnotation(ex.getClass(), ResponseStatus.class);
		if (rs != null && rs.value().is4xxClientError()) {
			ExceptionLogPolicy.record("advice.domain.mapped", ex, rs.value(), "html");
			response.setStatus(rs.value().value());
			populate(model, rs.value().value(), ex.getMessage());
			return "error";
		}
		ExceptionLogPolicy.record("advice.domain.unmapped", ex, HttpStatus.INTERNAL_SERVER_ERROR, "html");
		response.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
		populate(model, 500, ex.getMessage());
		return "error";
	}

	/**
	 * HF5 — 상태 문구는 인자로 받지 않고 {@link ErrorStatusLabels} 에서 파생한다. 종전에는 호출부마다
	 * 영어 reason phrase 를 직접 넘겨(예: "Conflict" · "Internal Error") 기본 {@code /error} 경로의 문구와
	 * 갈라졌다. 파생으로 바꿔 두 경로가 같은 표를 보게 한다.
	 */
	private static void populate(Model model, int status, String message) {
		model.addAttribute("status", status);
		model.addAttribute("statusLabel", ErrorStatusLabels.of(status));
		// S22-4 — JSON 응답(ApiErrorResponse)과 같은 화면 경계 다듬기를 오류 화면에도 적용한다(내부 식별자 제거, 대시와 가운뎃점 변환).
		model.addAttribute("message", UserFacingMessage.withoutInternalIds(message));
		// HF80: 옆 메뉴의 계정 구획(이름, 비밀번호 변경, 로그아웃)과 메뉴 잠금이 오류 화면에서도 보이게 한다.
		model.addAttribute(CurrentUserModelAdvice.ATTRIBUTE, CurrentUserModelAdvice.resolve());
	}
}
