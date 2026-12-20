package com.example.serverprovision.global.security.springsecurity.guest.authentication;

import com.example.serverprovision.execution.entity.GuestServer;
import com.example.serverprovision.execution.repository.GuestServerRepository;
import com.example.serverprovision.execution.vo.GuestToken;
import com.example.serverprovision.global.security.springsecurity.guest.GuestCredential;
import com.example.serverprovision.global.security.springsecurity.guest.GuestPrincipal;
import com.example.serverprovision.global.security.springsecurity.guest.ServingTokenLookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 회수된 서버는 헤더 토큰으로도 서빙 토큰으로도 principal 이 되지 못한다. 활성 서버의 인증은 그대로다. */
@ExtendWith(MockitoExtension.class)
class GuestPrincipalResolverTest {

	private static final UUID GUEST_ID = UUID.randomUUID();
	private static final UUID SYSTEM_UUID = UUID.randomUUID();
	private static final String TOKEN = "a3f9d2c8b41e4f7a9c0d5e6f7a8b9c1d";

	@Mock GuestServerRepository guestServerRepository;
	@Mock ServingTokenLookup ubuntuLookup;

	private GuestPrincipalResolver resolver;

	@BeforeEach
	void setUp() {
		given(ubuntuLookup.kind()).willReturn(GuestCredential.ServingKind.UBUNTU);
		resolver = new GuestPrincipalResolver(guestServerRepository, List.of(ubuntuLookup));
	}

	private static GuestServer active() {
		return GuestServer.builder().id(GUEST_ID).systemUUID(SYSTEM_UUID).build();
	}

	private static GuestServer decommissioned() {
		GuestServer server = active();
		server.decommission(LocalDateTime.now());
		return server;
	}

	@Test
	@DisplayName("헤더 토큰 — 활성 서버의 토큰은 그 서버의 principal 이 된다")
	void headerToken_activeServer() {
		given(guestServerRepository.findByGuestToken(new GuestToken(TOKEN))).willReturn(Optional.of(active()));

		assertThat(resolver.resolve(new GuestCredential.HeaderToken(TOKEN)))
				.contains(new GuestPrincipal(GUEST_ID, SYSTEM_UUID));
	}

	@Test
	@DisplayName("헤더 토큰 — 회수된 서버의 토큰은 저장소에 남아 있어도 빈 값이다(위조 토큰과 같다)")
	void headerToken_decommissionedServer() {
		given(guestServerRepository.findByGuestToken(new GuestToken(TOKEN))).willReturn(Optional.of(decommissioned()));

		assertThat(resolver.resolve(new GuestCredential.HeaderToken(TOKEN))).isEmpty();
	}

	@Test
	@DisplayName("헤더 토큰 — 저장소에 없는 토큰과 빈 토큰은 빈 값이고, 빈 토큰은 저장소를 묻지 않는다")
	void headerToken_unknownOrBlank() {
		given(guestServerRepository.findByGuestToken(new GuestToken("bad"))).willReturn(Optional.empty());

		assertThat(resolver.resolve(new GuestCredential.HeaderToken("bad"))).isEmpty();
		assertThat(resolver.resolve(new GuestCredential.HeaderToken(" "))).isEmpty();
		assertThat(resolver.resolve(new GuestCredential.HeaderToken(null))).isEmpty();
		// 저장소는 "bad" 한 번만 묻는다. 빈 토큰과 null 은 묻기 전에 걸러진다.
		verify(guestServerRepository, times(1)).findByGuestToken(any());
	}

	@Test
	@DisplayName("서빙 토큰 — 발급소가 기억하는 활성 서버는 principal 이 된다")
	void servingToken_activeServer() {
		UUID token = UUID.randomUUID();
		given(ubuntuLookup.guestOf(token)).willReturn(Optional.of(GUEST_ID));
		given(guestServerRepository.findById(GUEST_ID)).willReturn(Optional.of(active()));

		assertThat(resolver.resolve(new GuestCredential.ServingToken(token, GuestCredential.ServingKind.UBUNTU)))
				.contains(new GuestPrincipal(GUEST_ID, SYSTEM_UUID));
	}

	@Test
	@DisplayName("서빙 토큰 — 발급소에 토큰이 남아 있어도 그 서버가 회수됐으면 빈 값이다")
	void servingToken_decommissionedServer() {
		UUID token = UUID.randomUUID();
		given(ubuntuLookup.guestOf(token)).willReturn(Optional.of(GUEST_ID));
		given(guestServerRepository.findById(GUEST_ID)).willReturn(Optional.of(decommissioned()));

		assertThat(resolver.resolve(new GuestCredential.ServingToken(token, GuestCredential.ServingKind.UBUNTU))).isEmpty();
	}

	@Test
	@DisplayName("서빙 토큰 — 발급소가 토큰을 기억해도 그 서버가 저장소에 없으면(영구 삭제) 빈 값이다")
	void servingToken_purgedServer() {
		UUID token = UUID.randomUUID();
		given(ubuntuLookup.guestOf(token)).willReturn(Optional.of(GUEST_ID));
		given(guestServerRepository.findById(GUEST_ID)).willReturn(Optional.empty());

		assertThat(resolver.resolve(new GuestCredential.ServingToken(token, GuestCredential.ServingKind.UBUNTU))).isEmpty();
	}

	@Test
	@DisplayName("서빙 토큰 — 발급소가 모르는 토큰, 발급소가 없는 종류, 값이 없는 토큰은 빈 값이다")
	void servingToken_unknown() {
		UUID token = UUID.randomUUID();
		given(ubuntuLookup.guestOf(token)).willReturn(Optional.empty());

		assertThat(resolver.resolve(new GuestCredential.ServingToken(token, GuestCredential.ServingKind.UBUNTU))).isEmpty();
		assertThat(resolver.resolve(new GuestCredential.ServingToken(token, GuestCredential.ServingKind.RHEL))).isEmpty();
		assertThat(resolver.resolve(new GuestCredential.ServingToken(null, GuestCredential.ServingKind.UBUNTU))).isEmpty();
	}
}
