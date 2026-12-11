package com.example.serverprovision.management.bios.service.approval;

import com.example.serverprovision.global.security.springsecurity.domain.Role;
import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.bios.repository.BiosRepository;
import com.example.serverprovision.management.bios.spi.BiosFirmwareUseProbe;
import com.example.serverprovision.management.bios.spi.BiosMaterialPresence;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.management.board.enums.Vendor;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.exception.BiosSettingTemplateNotFoundException;
import com.example.serverprovision.provisioning.biossetting.exception.BiosTemplateFirmwareRejectedException;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSettingTemplateRepository;
import com.example.serverprovision.provisioning.biossetting.service.BiosRegistryResolver;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateCompatibilityAdder;
import com.example.serverprovision.provisioning.biossetting.service.BiosTemplateFirmwarePolicy;
import com.example.serverprovision.provisioning.biossetting.vo.BiosSettingValues;
import com.example.serverprovision.provisioning.biossetting.vo.BiosVersion;
import com.example.serverprovision.provisioning.biossetting.vo.ResolvedBiosRegistry;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeName;
import com.example.serverprovision.provisioning.domain.vo.BiosAttributeValue;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.example.serverprovision.support.BiosTemplateFixtures.enumAttr;
import static com.example.serverprovision.support.BiosTemplateFixtures.menu;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * 승인과 호환 추가가 한 트랜잭션인지를 실제 트랜잭션과 실제 DB 로 확인한다. 템플릿 하나라도 거절되면 승인 행도 바뀌지 않아야 하고,
 * 호환 하나를 더하면 템플릿의 버전이 올라야 한다. 되돌림과 버전의 증가는 mock 으로 볼 수 없다.
 */
@DataJpaTest
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@ActiveProfiles("repo-test")
@Import({BiosFirmwareApprovalService.class, BiosFirmwareApprovalPolicy.class, BiosTemplateCompatibilityAdder.class,
        BiosTemplateFirmwarePolicy.class, BiosApprovalWithTemplatesJpaTest.Fixtures.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BiosApprovalWithTemplatesJpaTest {

    private static final Set<Role> SUPER = Set.of(Role.SUPER_ADMIN, Role.ADMIN, Role.USER);

    @TestConfiguration
    static class Fixtures {
        @Bean
        Clock clock() {
            return Clock.systemDefaultZone();
        }
    }

    @Autowired PlatformTransactionManager transactionManager;
    @Autowired EntityManager em;
    @Autowired BiosFirmwareApprovalService service;
    @Autowired BiosRepository biosRepository;
    @Autowired BiosSettingTemplateRepository templateRepository;

    @MockitoBean BiosRegistryResolver registryResolver;
    @MockitoBean BiosMaterialPresence materials;
    @MockitoBean BiosFirmwareUseProbe firmwareUseProbe;

    private TransactionTemplate tx;
    private Long boardId;
    private Long newFirmwareId;
    private Long matchingTemplateId;
    private Long mismatchedTemplateId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        // H2 의 JSON 칸은 글자를 JSON 문자열로 감싸 저장해 변환기가 값을 다시 읽지 못한다. 이 테스트에서만 글자 칸으로 둔다
        tx.executeWithoutResult(status -> em.createNativeQuery(
                "alter table bios_setting_template alter column values_json set data type varchar(4000)").executeUpdate());
        tx.executeWithoutResult(status -> {
            BoardModel board = BoardModel.builder().vendor(Vendor.GIGABYTE).modelName("MS73-HB1").build();
            em.persist(board);
            BoardBIOS base = persistFirmware(board, "F46");
            base.approve("root", java.time.LocalDateTime.of(2026, 12, 1, 9, 0));
            BoardBIOS newFirmware = persistFirmware(board, "F47");
            boardId = board.getId();
            newFirmwareId = newFirmware.getId();
            matchingTemplateId = persistTemplate("표준", base, "Disable");
            mismatchedTemplateId = persistTemplate("성능", base, "Auto");
        });
        given(materials.hasBoth(any())).willReturn(true);
        given(firmwareUseProbe.inUseReason(any())).willReturn(Optional.empty());
        // 승인하는 펌웨어의 속성 JSON 은 Enable 과 Disable 만 받는다
        given(registryResolver.materialsOf(any())).willReturn(Optional.of(ResolvedBiosRegistry.of(
                menu(enumAttr("E1", "SpeedStep", "Enable", "Enable", "Disable")), BiosVersion.of("F47"), "채집")));
    }

    private BoardBIOS persistFirmware(BoardModel board, String version) {
        BoardBIOS bios = BoardBIOS.builder().boardModel(board).name("MS73-HB1 BIOS").version(version)
                .treeRootPath("/opt/fw/bios/" + version).entrypointRelativePath("image.RBU")
                .manifestHash("0".repeat(64)).build();
        em.persist(bios);
        return bios;
    }

    private Long persistTemplate(String name, BoardBIOS base, String speedStep) {
        BiosSettingTemplate template = BiosSettingTemplate.builder().name(name).baseBios(base)
                .values(new BiosSettingValues(Map.of(BiosAttributeName.of("E1"), BiosAttributeValue.ofString(speedStep))))
                .build();
        em.persist(template);
        return template.getId();
    }

    @AfterEach
    void cleanUp() {
        tx.executeWithoutResult(status -> {
            em.createNativeQuery("delete from bios_setting_template_compat").executeUpdate();
            em.createNativeQuery("delete from bios_setting_template").executeUpdate();
            em.createNativeQuery("delete from board_bios").executeUpdate();
            em.createNativeQuery("delete from board_model").executeUpdate();
        });
    }

    private boolean approvedInDb() {
        return tx.execute(status -> biosRepository.findById(newFirmwareId).orElseThrow().isApproved());
    }

    private BiosSettingTemplate reloaded(Long templateId) {
        return tx.execute(status -> templateRepository.findAllByIdInOrderByIdAsc(List.of(templateId)).getFirst());
    }

    @Test
    @DisplayName("승인과 호환 추가가 함께 커밋된다. 호환 하나를 더한 템플릿은 버전이 1 오르고 값은 그대로다")
    void approveAndAddCommitTogether() {
        long versionBefore = reloaded(matchingTemplateId).getVersion();

        int added = service.approve(boardId, newFirmwareId, List.of(matchingTemplateId), SUPER, "root");

        assertThat(added).isEqualTo(1);
        assertThat(approvedInDb()).isTrue();
        BiosSettingTemplate template = reloaded(matchingTemplateId);
        assertThat(template.getCompatibleFirmwares()).extracting(BoardBIOS::getId).containsExactly(newFirmwareId);
        assertThat(template.getVersion()).isEqualTo(versionBefore + 1);
        assertThat(template.getValues().entries().get(BiosAttributeName.of("E1")).jsonValue()).isEqualTo("Disable");
        assertThat(reloaded(mismatchedTemplateId).getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("고른 템플릿 가운데 하나라도 값이 맞지 않으면 승인도 되돌려진다. 먼저 더한 템플릿도 바뀌지 않는다")
    void mismatchRollsBackApproval() {
        long versionBefore = reloaded(matchingTemplateId).getVersion();

        assertThatThrownBy(() -> service.approve(boardId, newFirmwareId,
                List.of(matchingTemplateId, mismatchedTemplateId), SUPER, "root"))
                .isInstanceOf(BiosTemplateFirmwareRejectedException.class)
                .hasMessage("BIOS 세팅 템플릿(성능)의 값이 이 펌웨어와 맞지 않게 바뀌었습니다. 승인 창을 다시 열어야 합니다.");

        assertThat(approvedInDb()).isFalse();
        BiosSettingTemplate template = reloaded(matchingTemplateId);
        assertThat(template.getCompatibleFirmwares()).isEmpty();
        assertThat(template.getVersion()).isEqualTo(versionBefore);
    }

    @Test
    @DisplayName("없는 템플릿이 섞여 있어도 승인이 되돌려진다")
    void missingTemplateRollsBackApproval() {
        assertThatThrownBy(() -> service.approve(boardId, newFirmwareId, List.of(matchingTemplateId, 999_999L), SUPER, "root"))
                .isInstanceOf(BiosSettingTemplateNotFoundException.class);

        assertThat(approvedInDb()).isFalse();
        assertThat(reloaded(matchingTemplateId).getCompatibleFirmwares()).isEmpty();
    }

    @Test
    @DisplayName("고른 템플릿이 없으면 승인만 커밋된다")
    void approveOnly() {
        assertThat(service.approve(boardId, newFirmwareId, List.of(), SUPER, "root")).isZero();

        assertThat(approvedInDb()).isTrue();
        assertThat(reloaded(matchingTemplateId).getCompatibleFirmwares()).isEmpty();
    }
}
