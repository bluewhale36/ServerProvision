# 권한 원장

화면과 요청마다 어느 계정이 무엇을 할 수 있는지 모은 표다. 판정은 코드 여러 곳에 흩어져 있어서, 이 표가 없으면 새 화면을 만들 때마다 코드를 뒤져야 한다. 권한 판정을 새로 만들거나 바꾼 슬라이스는 같은 PR 에서 이 문서를 고친다(CLAUDE.md 의 등록 규칙).

## 등급

| 등급 | 화면 이름 | 함께 가지는 등급 |
|---|---|---|
| `SUPER_ADMIN` | 최고 관리자 | 관리자, 사용자 |
| `ADMIN` | 관리자 | 사용자 |
| `USER` | 사용자 | 없음 |

- 높은 등급은 낮은 등급을 함께 가진다. 저장할 때 `Role.expand` 가 아래 등급 행을 함께 넣으므로 `hasRole("ADMIN")` 은 최고 관리자에게도 참이다.
- 첫 계정은 최고 관리자가 된다(`/signup` 부트스트랩). 그 뒤 계정은 최고 관리자가 사용자 관리에서 만든다.
- 게스트 서버(베어메탈)는 사람 계정이 아니다. 머신 권한(`MachineAuthority`)으로 따로 판정한다(아래 '게스트 채널').

## 판정이 걸리는 세 층

| 층 | 무엇을 막는가 | 구현 |
|---|---|---|
| URL 인가 | 경로 전체 | `SecurityConfig`, `GuestSecurityConfig` 의 `authorizeHttpRequests`. 거절은 `ReasonedAccessDeniedHandler` 가 사유와 함께 403 으로 돌려준다 |
| 도메인 정책 | 한 화면 안의 특정 동작 | 정책 메서드가 막힌 사유 문장을 돌려준다(예: `BiosMaterialPolicy.manageBlock`, `UserAction.blockReason`, `SystemSetting.isAccessible`). 서버 가드는 그 사유로 예외를 던진다 |
| 경로 가드 | 한 자원의 상태 변경 요청 전부 | `RoleGuardInterceptor` 를 그 자원의 경로에 건다(`BiosEditWebConfig`, `BoardEditWebConfig`, `SystemAssetGuardWebConfig`). GET, HEAD, OPTIONS 밖의 요청을 도메인의 동작 enum 으로 판정하고 도메인 403 예외를 던진다. 진입로가 많아 핸들러마다 판정을 두면 빠지기 쉬운 자원에 쓴다 |
| 화면 표시 | 버튼, 메뉴 | 컨트롤러가 도메인 정책의 결과를 모델 값으로 넘기고 템플릿은 그 값만 본다 |

- 화면은 Thymeleaf 의 `sec:authorize` 를 쓰지 않는다. 등급 조건을 템플릿에 따로 적으면 서버 규칙과 어긋날 수 있고, `sec:authorize` 는 그리거나 숨기는 것만 할 수 있어 막힌 사유를 보일 수 없기 때문이다. UI 차단 조건과 서버 가드는 같은 정책 메서드를 부른다(CLAUDE.md 의 예외 원칙).
- 막는 버튼은 숨기지 않고 비활성으로 두고 사유를 보인다. 사유 없이 숨겨도 되는 것은 그 등급에게 아예 없는 메뉴뿐이다(예: 사이드바의 사용자 관리).
- 현재 사용자의 등급은 `CurrentActor.roles()` 로 읽는다. 사이드바와 계정 표시는 `CurrentUserModelAdvice` 의 `currentUser` 를 본다.

## 관리 화면(사람 계정)

| 화면과 경로 | 동작 | 필요 등급 | 막는 자리 | 화면 표시 | 생긴 단계 |
|---|---|---|---|---|---|
| 정적 자산 `/global/**` 등, `/login` | 열람 | 없음 | `SecurityConfig` permitAll | 없음 | S18 |
| 최초 관리자 등록 `/signup` | 계정 생성 | 관리자 계정이 아직 없을 때 누구나 | `SignupAccessPolicy`(그 뒤에는 비인증 로그인 화면, 인증 403) | 로그인 화면의 등록 링크(`UsersService.bootstrapOpen`) | S18, MA8 |
| 그 밖의 모든 관리 화면 | 열람, 조작 | 사용자 이상 | `SecurityConfig` 의 `anyRequest().authenticated()` | 없음 | S18 |
| 사용자 관리 `/users/**` | 목록, 생성, 등급 변경, 비활성화, 활성화, 비밀번호 지정 | 최고 관리자 | `SuperAdminOnlyPolicy`(URL), `UserManagementService` 가 행위자를 잠금 아래에서 다시 확인 | 사이드바 메뉴를 최고 관리자에게만 그림(`currentUser.superAdmin`) | MA8, HF29 |
| 사용자 관리의 동작별 제약 | 자기 자신의 등급 변경, 비활성화, 비밀번호 지정 금지. 같은 등급 재지정 금지. 최고 관리자가 한 명 이상 남아야 함 | 최고 관리자 | `UserAction.blockReason`, `UserAction.levelChangeBlockReason`, `UserManagementService` 의 마지막 확인 | 상세 화면 버튼과 등급 선택지를 비활성 + 사유 | MA8 |
| 비밀번호 변경 `/password/change` | 본인 비밀번호 변경 | 사용자 이상(본인만) | 인증된 본인 세션 | 없음 | S18 |
| 시스템 설정 `/system/settings` | 설정 항목 열람, 저장 | 항목마다 최소 등급(`SystemSettingKey.defaultMinRole`, 행에 따로 저장된 값이 있으면 그 값) | `SystemSettingService.assertAccessible`, 거절은 `SystemSettingAccessDeniedException` 403 | 등급이 모자라는 항목은 목록에서 빠짐(`accessibleSettings`) | U7 |
| 시스템 설정 중 프로비저닝 허용 대역 | 저장 | 최고 관리자 | 위와 같음 | 위와 같음 | U7, HF35 |
| 메인보드 지원 승인, 해제 `/management/board/{id}/support/**` | 지원으로 승인, 미검증으로 되돌리기 | 최고 관리자 | `BoardSupportPolicy.permissionBlock`, 거절은 `BoardAccessDeniedException(SUPPORT_CHANGE)` 403. 순서는 보드 404, 권한 403, 상태와 전제 409 | 셋째 칸 '지원 상태' 행의 버튼 비활성 + 사유(권한이 먼저) | S23-2-3 |
| 게스트 서버 프로비저닝 개시 중 미검증 보드 | 검증 개시 | 최고 관리자(경고와 확인 창) | `ProvisioningStartBlocks`(최고 관리자만 미검증 보드를 넘긴다), 거절은 `ProvisioningStartRejectedException.boardBlocked` 409 | 개시 버튼 비활성 + 안내 줄 사유, 최고 관리자에게는 경고 한 줄과 확인 창 | S23-2-3 |
| 메인보드의 등록, 수정, 상태 전환 `/management/board/**` | 등록 화면과 수정 화면, 등록, 수정, 활성 전환, 휴지통 이동, 복구, 사용 중단 권고와 해제, 영구 삭제 | 관리자 이상 | 경로 가드 `BoardEditWebConfig`(`BoardAction.EDIT`), 거절은 `BoardAccessDeniedException(EDIT)` 403. 지원 승인 경로는 가드에서 빠져 있다. 순서는 권한 403 이 먼저다 | 등록, 수정, 삭제, 상태 전환 버튼 비활성 + 사유(`editBlockReason`). PXE 부팅 때의 자동 등록은 이 경로를 지나지 않는다 | S25-1 |
| BIOS 펌웨어의 등록, 수정, 순위, 상태 전환 `/management/bios/**` | 등록 화면과 수정 화면, 올리기 의도와 올리기, 두 확인 창의 진행과 교체와 취소, 수정, 순위 변경, 활성 전환, 휴지통 이동, 복구, 사용 중단 권고와 해제, 영구 삭제 | 관리자 이상 | 경로 가드 `BiosEditWebConfig`(`BiosAction.EDIT`), 거절은 `BiosAccessDeniedException(EDIT)` 403. 승인, 자료, 무결성 다시 검증 경로는 가드에서 빠져 있다 | 등록, 수정, 삭제, 상태 전환 버튼 비활성 + 사유, 순위 드래그 끔(`editBlockReason`) | S25-1 |
| BIOS 펌웨어 승인, 승인 취소 `/management/bios/{boardId}/bios/{biosId}/approval/**` | 승인, 승인 취소, 두 확인 창의 조각 받기(`…/approve/confirm`, `…/revoke/confirm`), 승인하면서 고른 BIOS 세팅 템플릿에 호환 펌웨어로 추가 | 최고 관리자 | `BiosFirmwareApprovalPolicy.permissionBlock`(`BiosAction.APPROVAL_CHANGE`), 거절은 `BiosAccessDeniedException(APPROVAL_CHANGE)` 403. 순서는 펌웨어 404, 권한 403, 상태와 전제 409. 확인 창의 조각은 `BiosApprovalConfirmQueryService` 가 같은 판정으로 404 와 403 을 답하고, 상태와 전제에 걸리면 200 으로 사유를 담아 내린다. 호환 추가는 승인의 서비스 안에서만 돌아 따로 판정하지 않는다(템플릿 수정은 사용자 이상이지만 승인 창의 추가는 승인의 등급을 따른다) | 셋째 칸 '승인 상태' 필드의 버튼 비활성 + 사유(권한이 먼저). 버튼이 열려 있을 때만 확인 창이 뜬다 | S25-1, S25-6 |
| 자원 무결성 점검의 내용 변경 수용 `/maintenance/reconciliation/drifts/{driftId}/accept-hash/**` | 내용 변경의 [해결](현재 내용을 정본으로 수용), 그 확인 창의 조각 받기(`…/accept-hash/confirm`). 자원 종류와 무관하다(BIOS, BMC 펌웨어, ISO, Driver/Utility). 승인된 BIOS 펌웨어를 수용하면 승인이 미검증으로 돌아간다 | 최고 관리자 | `HashAcceptService.permissionBlock`(`DriftAction.ACCEPT_CONTENT`), 거절은 `DriftAccessDeniedException` 403. 순서는 권한 403, 시스템 해결 꺼짐 409, 드리프트 404, 종류와 상태 409, 자원명 불일치. 확인 창의 조각도 같은 판정으로 403 을 답한다. 승인 취소는 `BiosContentAcceptEffect` 가 수용의 트랜잭션 안에서 하며 따로 판정하지 않는다(수용의 등급이 승인 취소의 등급과 같다) | 점검 목록과 드리프트 상세의 [해결] 비활성 + 사유(권한이 드리프트 자신의 사유보다 먼저). 화면은 종류별 사유를 `DriftAction.blockReasons` 한 곳에서 받는다. 등급을 보지 않는 종류의 [해결] 과 [보관] 은 그대로다 | HF67 |
| 자원 무결성 점검의 마커 서명 재발급 `/maintenance/reconciliation/reissue-all-markers`, `/maintenance/reconciliation/drifts/{driftId}/apply` | 관리 도구의 [마커 서명 재발급](전체), 마커 서명 불일치의 [해결](한 자원), [전체 해결] 에 든 마커 서명 불일치. 재발급은 마커에 적힌 지문이 아니라 DB 의 등록 지문으로 서명한다 | 최고 관리자 | `DriftAction.REISSUE_SIGNATURE`. 전체는 `PathReconciliationService.triggerReissueAllSignatures`, 한 자원은 `PathReconciliationService.applyAs`(`DriftAction.deniedFor`), 거절은 `DriftAccessDeniedException` 403. 한 자원의 순서는 드리프트 404, 권한 403, 상태와 종류 409, 시스템 해결 꺼짐 409. [전체 해결] 은 `DriftBulkApplyService` 가 등급이 모자란 종류를 대상에서 뺀다. 다른 종류의 [해결] 은 등급을 보지 않는다. 휴지통에서 복구할 때 마커를 새로 만들어 서명하는 길(`TrashLifecycleService`)은 이 등급을 보지 않고 자원의 복구 등급을 따른다. 그 서명도 등록 지문을 쓰므로 바뀐 내용이 정본이 되지는 않는다 | 관리 도구의 [마커 서명 재발급] 비활성 + 사유(`reissueBlockReason`), 마커 서명 불일치의 [해결] 비활성 + 사유(`permissionBlocks`). [전체 해결] 의 건수는 그 등급이 처리할 수 있는 것만 센다 | HF67 |
| 자원 무결성 점검의 그 밖의 조작 `/maintenance/reconciliation/scan`, `/maintenance/reconciliation/drifts/{driftId}/recheck`, `…/apply`, `…/resolve-duplicate`, `…/snooze`, `…/unsnooze`, `/maintenance/reconciliation/drifts/apply-all`, `/maintenance/reconciliation/reports/{reportId}/apply-all` | 빠른 점검과 정밀 점검 시작(같은 경로, `deep` 값으로 갈린다), 한 건 다시 점검, 마커 서명 불일치가 아닌 드리프트의 [해결] 과 [전체 해결], 중복 해결, 보관, 보관 해제. 점검은 파일을 읽어 견주기만 하고 아무것도 정본으로 받아들이지 않는다. 스케줄러와 마커 서명 재발급 뒤의 자동 점검도 같은 점검을 돌린다 | 사용자 이상 | `SecurityConfig` 의 `anyRequest().authenticated()`. 컨트롤러와 서비스는 등급을 보지 않는다. 점검이 이미 돌고 있으면 `ReconciliationAlreadyRunningException` 409. 정밀 점검 시작의 등급은 2026-12-25 사용자 결정으로 그대로 둔다 | 없음 | MK1, HF4, MK4-1(등급 기록은 HF76) |
| ISO 등록 `/management/os/{osId}/iso`, `/management/os/{osId}/iso/upload-intent`, `/management/os/{osId}/iso/upload` | ISO 올리기, 서버에 있는 파일의 경로로 등록. 둘 다 새 ISO 자원을 만들고 그 파일의 지문을 등록 지문으로 삼는다. 이미 있는 자원의 등록 지문을 바꾸는 길은 최고 관리자의 내용 변경 수용뿐이다 | 사용자 이상 | `SecurityConfig` 의 `anyRequest().authenticated()`. `IsoRegistrationService` 가 허용 폴더 밖의 경로, 같은 OS 의 살아 있는 ISO 가 쓰는 경로, 표지 파일이 남은 경로, 같은 OS 에 같은 내용의 살아 있는 ISO 를 거절한다. 서버 경로 등록의 등급은 2026-12-25 사용자 결정으로 그대로 둔다 | 없음 | MA1(등급 기록은 HF76) |
| 시스템 자산의 무결성 봉인 `/system/asset/{area}/seal` | 구획 단위 봉인(진단 리눅스 부팅 자산, TFTP 부팅 인프라 자산). 지금 디스크에 있는 파일을 새 기준으로 적는 일이라 내용 변경 수용과 같은 등급이다 | 최고 관리자 | 경로 가드 `SystemAssetGuardWebConfig`(`SystemAssetAction.SEAL`), 거절은 `SystemAssetAccessDeniedException` 403. 순서는 권한 403, 구획 404, 봉인 미지원과 서빙 비활성 409 | 시스템 자산 화면과 운영 설정 화면의 맨 위 판이 사유를 한 번 말하고 [봉인] 은 비활성 + 사유(`SystemAssetOverviewResponse.sealDeniedReason`, 구획마다 `sealBlockReason`) | E1-I-3-a(등급은 HF77) |
| 진단 자산의 교체와 되돌리기 `/system/diagnostic-asset/{slot}/replace`, `/system/diagnostic-asset/{slot}/versions/{versionId}/rollback` | 파일 교체, 보관된 버전으로 되돌리기. 둘 다 끝에 스스로 다시 봉인한다 | 최고 관리자 | 경로 가드 `SystemAssetGuardWebConfig`(`SystemAssetAction.REPLACE`, `/system/diagnostic-asset/**` 의 상태 변경 요청 전부), 거절은 `SystemAssetAccessDeniedException` 403. 순서는 권한 403, 슬롯 404, 서빙 비활성과 교체 대상 아님 409, 그다음이 빈 파일 400(교체)과 버전 404(되돌리기) | 진단 자산 상세의 맨 위 판이 사유를 한 번 말하고 [교체], [되돌리기] 는 비활성 + 사유(`DiagnosticAssetIntegrityService.loadGate`) | E1-I-2-a, E1-I-2-b-2(등급은 HF77) |
| 시스템 자산의 그 밖의 조작 `/system/asset/settings`, `/system/asset/recheck`, `/system/windows-install/oem-sync` | 이력 보존 개수 저장, 무결성 다시 확인(파일을 읽어 견주기만 한다), Windows 드라이버 페이로드 조립 | 사용자 이상 | `SecurityConfig` 의 `anyRequest().authenticated()`. 컨트롤러와 서비스는 등급을 보지 않는다. 2026-12-25 사용자 결정(봉인과 진단 자산 교체만 최고 관리자)에 들지 않아 그대로 둔다 | 없음 | E1-I-3-a, E4-1-a-4(등급 기록은 HF77) |
| BIOS 펌웨어의 BIOS 자료 `/management/bios/{boardId}/bios/{biosId}/materials/**` | 올리기 화면, 올리기, 지우기 | 관리자 이상 | `BiosMaterialPolicy.manageBlock`(`BiosAction.MATERIAL_MANAGE`), 거절은 `BiosAccessDeniedException(MATERIAL_MANAGE)` 403. 순서는 펌웨어 404, 권한 403, 입력 400, 승인 잠금과 채집본 409. 올리기 화면도 같은 판정이라 승인된 펌웨어의 화면은 409 로 열리지 않는다 | 셋째 칸의 [자료 올리기] 비활성 + 사유, 지울 수 없는 자료는 [삭제] 를 그리지 않음 | S23-2-1, S25-1 |
| 게스트 서버의 BIOS 자료 수집 `/provisioning/server/{id}/bios-collection/**` | 수집 시작, 수집 재시도 | 관리자 이상 | `BiosCollectionCommandService`(`BiosAction.COLLECT`), 거절은 `BiosCollectionForbiddenException` 403. 순서는 권한 403, 서버와 펌웨어 404, 시작 조건 409. 시작 조건은 `BiosCollectionEligibility` 가 정한다 | 다음 행동의 [BIOS 자료 수집] 과 [BIOS 자료 수집 재시도]. 사용자 등급에게는 두 버튼이 없다(그 등급에게 없는 기능이다). 관리자 이상에게는 시작 조건에 걸리면 비활성 + 사유. 수집의 진행과 결과는 모든 등급에 보인다 | S25-5-1 |
| BIOS 파일 관리의 펌웨어 칸에서 시작하는 BIOS 자료 수집 `/management/bios/{boardId}/bios/{biosId}/collection/**` | 서버 목록 조각 받기, 수집 시작 | 관리자 이상 | `BiosCollectionQueryService.serverPickerOf` 와 `BiosCollectionCommandService.startFromFirmware`(`BiosAction.COLLECT`), 거절은 `BiosCollectionForbiddenException` 403. 이 경로는 BIOS 수정 등급의 경로 가드(`BiosEditWebConfig`)에서 빠져 있고 수집 서비스가 판정한다. 순서는 400, 권한 403, 서버 404, 메인보드와 펌웨어의 짝 404, 시작 조건 409. 승인된 펌웨어도 받는다(재수집) | 펌웨어 칸의 [BIOS 자료 수집]. 사용자 등급에게는 비활성이고 사유는 화면 위 안내 띠가 말한다. 관리자 이상에게는 비활성 펌웨어와 수집 중인 펌웨어에서 비활성 + 사유. 고르기 창의 서버 줄은 고를 수 없으면 사유와 함께 비활성 | S25-5-3 |
| 휴지통 화면의 메인보드, BIOS 펌웨어 `/maintenance/trash/{종류}/{id}/**` | 복구, 보존 기간 연장, 영구 삭제, 유령 기록 정리 | 관리자 이상(그 밖의 자원 종류는 사용자 이상) | `TrashActionGuards`(도메인이 `TrashActionGuard` 를 끼운 종류만), 등급과 문장은 `BiosAction.TRASH_MANAGE`, `BoardAction.TRASH_MANAGE`, 거절은 그 도메인의 403 예외 | 그 행의 버튼 비활성 + 사유(`TrashItemResponse.permissionBlock`), 표 위의 띠 | S25-1 |

## 계정 상태에 따른 제약

| 상태 | 무엇이 막히는가 | 막는 자리 | 생긴 단계 |
|---|---|---|---|
| 비활성 계정 | 로그인 | `UserDetails_Impl.isEnabled` | MA8 |
| 초기 비밀번호 계정 | 비밀번호 변경 화면 밖의 모든 화면(로그인, 로그아웃, 오류, 정적 자산, 게스트 채널, 배경 작업 폴링 제외) | `MustChangePasswordInterceptor`, 제외 경로는 `MustChangePasswordWebConfig` | S18 |
| 등급이 바뀌거나 비활성화된 계정 | 열려 있던 세션 | `UserAction.expiresSessions` 인 동작이 끝나면 세션 만료 | MA8 |

## 게스트 채널(머신)

`/api/pxe/v1/**` 는 `GuestSecurityConfig`(`@Order(1)`)의 전용 체인이 받는다. 모든 경로는 출발지가 프로비저닝 허용 대역 안이어야 한다(`ProvisioningLanPolicy`, 대역 정본은 시스템 설정. 루프백은 늘 허용).

| 경로 | 필요 권한 | 판정 | 생긴 단계 |
|---|---|---|---|
| `/api/pxe/v1/assets/agent.sh` | 허용 대역만(credential 없음) | `lanOnly` | S19 |
| `/api/pxe/v1/boot`, `/api/pxe/v1/assets/**` | 허용 대역 + `PXE_BOOT` | PXE 부팅 계정 Basic 인증(`PxeBootAuthenticationProvider`) | S19 |
| 설치 서빙 경로 `/api/pxe/v1/<종류>/<토큰>/**`(종류 `windows`, `firmware`, `rhel`, `ubuntu`) | 허용 대역 + 그 종류로 발급된 살아 있는 서빙 토큰 | 경로 토큰을 종류별 발급소에서 찾는다(`GuestCredentialConverter`, `GuestPrincipalResolver`, 종류 목록은 `GuestCredential.ServingKind`). 없거나 회수된 토큰은 401 | S19-1, E4-1-b-4-2, E4-1-c-1 |
| 그 밖의 게스트 경로(체크인, 보고 등) | 허용 대역 + `GUEST` | 게스트 토큰 체인 | S19 |

## 새 권한 판정을 만들 때

1. 등급으로 판정한다면 정책 메서드 하나에 두고 막힌 사유 문장을 돌려주게 한다. 서버 가드와 화면 모델 값이 그 메서드를 함께 부른다. 한 자원의 상태 변경 요청 전부를 같은 등급으로 막는다면 핸들러마다 부르지 않고 경로 가드(`RoleGuardInterceptor`)를 쓴다. 그 자원의 컨트롤러 테스트에는 그 등급의 인증(`@WithMockUser`)이 필요하다.
2. 화면에서는 버튼을 비활성 + 사유로 막는다. `sec:authorize` 로 등급 조건을 템플릿에 적지 않는다.
3. 거절 예외는 403 으로 매핑되는 `DomainException` 하위로 만든다(`.claude/domain-conventions/new-exception.md`). 통합 테스트에 403 시나리오를 넣는다.
4. 이 문서의 표에 행을 더한다. 같은 PR 에 넣는다.
