package com.example.serverprovision.management.os.service.iso;

import com.example.serverprovision.global.orphan.OrphanRecoveryContext;
import com.example.serverprovision.management.os.service.iso.IsoRegistrationService.PreparedIsoRegistration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/** 격리된 ISO 를 다시 등록할 때 격리 전 이름을 이어 쓰는지 본다(MA9). */
class IsoOrphanRecoverySpiTest {

	private static final String PATH = "/opt/iso/rocky/Rocky-9.5-dvd.iso";

	private PreparedIsoRegistration relaunch(IsoRecoveryPayload payload) {
		IsoRegistrationLauncher launcher = Mockito.mock(IsoRegistrationLauncher.class);
		given(launcher.startRegistration(any())).willReturn("job-1");
		new IsoOrphanRecoverySpi(launcher).relaunch(new OrphanRecoveryContext(7L, PATH, "upload.iso", true, payload));
		ArgumentCaptor<PreparedIsoRegistration> captor = ArgumentCaptor.forClass(PreparedIsoRegistration.class);
		verify(launcher).startRegistration(captor.capture());
		return captor.getValue();
	}

	@Test
	@DisplayName("격리 때 이름이 있으면 그 이름으로 다시 등록한다")
	void relaunch_keepsQuarantinedName() {
		PreparedIsoRegistration prepared = relaunch(new IsoRecoveryPayload("desc", "h", "Rocky 9.5 설치본"));

		assertThat(prepared.name()).isEqualTo("Rocky 9.5 설치본");
		assertThat(prepared.resolvedPath()).isEqualTo(PATH);
		assertThat(prepared.description()).isEqualTo("desc");
	}

	@Test
	@DisplayName("이름 칼럼 전에 격리된 행이면 등록 경로의 파일 이름으로 다시 등록한다")
	void relaunch_legacyRowFallsBackToFileName() {
		PreparedIsoRegistration prepared = relaunch(new IsoRecoveryPayload("desc", "h", null));

		assertThat(prepared.name()).isEqualTo("Rocky-9.5-dvd.iso");
	}

	@Test
	@DisplayName("파일 이름이 128 자를 넘으면 기존 행을 채우는 DDL 과 같이 앞 128 자로 자른다")
	void nameOr_truncatesLongFileNameTo128() {
		String longName = "a".repeat(130) + ".iso";

		String name = new IsoRecoveryPayload("desc", "h", null).nameOr("/opt/iso/" + longName);

		assertThat(name).hasSize(128).isEqualTo(longName.substring(0, 128));
	}
}
