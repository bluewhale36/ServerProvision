package com.example.serverprovision.provisioning.biossetting.service;

import com.example.serverprovision.management.bios.entity.BoardBIOS;
import com.example.serverprovision.management.board.entity.BoardModel;
import com.example.serverprovision.provisioning.biossetting.entity.BiosSettingTemplate;
import com.example.serverprovision.provisioning.biossetting.enums.BiosMaterialOrigin;
import com.example.serverprovision.provisioning.biossetting.enums.BiosTemplateFirmwareBlock;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosRegistrySummary;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSnapshotRepository;
import com.example.serverprovision.provisioning.biossetting.repository.BiosSetupDataSummary;
import com.example.serverprovision.provisioning.biossetting.vo.BiosTemplateFitness;
import com.example.serverprovision.provisioning.exception.BiosResourceLoadException;
import com.example.serverprovision.provisioning.service.BiosSetupLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Optional;

import static com.example.serverprovision.support.BiosMaterialFixtures.approvedFirmware;
import static com.example.serverprovision.support.BiosMaterialFixtures.board;
import static com.example.serverprovision.support.BiosMaterialFixtures.registrySummary;
import static com.example.serverprovision.support.BiosMaterialFixtures.setupDataSummary;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedRegistry;
import static com.example.serverprovision.support.BiosMaterialFixtures.uploadedSetupData;
import static com.example.serverprovision.support.BiosTemplateFixtures.template;
import static com.example.serverprovision.support.BiosTemplateFixtures.values;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

/**
 * 읽을 수 없는 BIOS 자료를 만난 판정이 부른 쪽의 트랜잭션을 망가뜨리지 않는 것을 고정한다. 자료를 읽는 메서드와 판정에 실제
 * 트랜잭션 프록시를 세워 본다. mock 으로는 보이지 않는다. 예외가 프록시를 지나며 바깥 트랜잭션을 롤백 전용으로 표시하면,
 * 판정이 예외를 받아 답을 내도 바깥이 커밋할 때 실패해 서버 상세가 500 이 되고 굽기 워커가 주기마다 실패한다.
 */
@SpringJUnitConfig
class BiosTemplateFitnessTransactionTest {

    @Configuration
    @EnableTransactionManagement
    @Import({BiosRegistryResolver.class, BiosTemplateFirmwarePolicy.class})
    static class TransactionalBeans {

        @Bean
        DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }

    @MockitoBean BiosRegistrySnapshotRepository registryRepository;
    @MockitoBean BiosSetupDataSnapshotRepository setupDataRepository;
    @MockitoBean BiosSetupLoader loader;

    @Autowired BiosTemplateFirmwarePolicy policy;
    @Autowired PlatformTransactionManager transactionManager;

    private final BoardModel board = board(5L, "MS04-CE0");
    private final BoardBIOS f46 = approvedFirmware(46L, board, "F46");
    private final BiosSettingTemplate template = template(1L, "표준 BIOS", f46, values("TurboMode", "Disable"));

    @BeforeEach
    void materialsExistButCannotBeParsed() {
        given(registryRepository.findByBoardBios_Id(46L)).willReturn(Optional.of(uploadedRegistry(100L, f46, "{}")));
        given(setupDataRepository.findByBoardBios_Id(46L)).willReturn(Optional.of(uploadedSetupData(101L, f46)));
        given(loader.load(anyString(), any(), any())).willThrow(new BiosResourceLoadException("BIOS 자료 해석 실패"));
    }

    @Test
    @DisplayName("읽을 수 없는 자료: 부른 쪽의 트랜잭션 안에서 판정해도 그 트랜잭션은 롤백 전용이 되지 않고 그대로 커밋된다")
    void unreadableMaterials_leaveTheCallersTransactionCommittable() {
        TransactionTemplate callersTransaction = new TransactionTemplate(transactionManager);

        BiosTemplateFitness fitness = callersTransaction.execute(status -> {
            BiosTemplateFitness judged = policy.fitnessOf(template, template.getValues(), f46);
            assertThat(status.isRollbackOnly()).isFalse();
            return judged;
        });

        assertThat(fitness.verdict()).isEqualTo(BiosTemplateFitness.Verdict.UNREADABLE_MATERIALS);
    }

    @Test
    @DisplayName("읽을 수 없는 자료: 자격 판정도 예외 없이 고를 수 없다고 답하고, 부른 쪽의 트랜잭션은 롤백 전용이 되지 않는다")
    void unreadableMaterials_eligibilityInsideCallersTransaction() {
        given(registryRepository.existsByBoardBios_Id(46L)).willReturn(true);
        given(setupDataRepository.existsByBoardBios_Id(46L)).willReturn(true);
        given(registryRepository.findByBoardBios_IdIn(List.of(46L), BiosRegistrySummary.class))
                .willReturn(List.of(registrySummary(100L, 46L, BiosMaterialOrigin.UPLOADED, 1)));
        given(setupDataRepository.findByBoardBios_IdIn(List.of(46L), BiosSetupDataSummary.class))
                .willReturn(List.of(setupDataSummary(101L, 46L, BiosMaterialOrigin.UPLOADED, 1)));
        TransactionTemplate callersTransaction = new TransactionTemplate(transactionManager);

        Optional<BiosTemplateFirmwareBlock> block = callersTransaction.execute(status -> {
            Optional<BiosTemplateFirmwareBlock> judged = policy.eligibilityBlock(f46);
            assertThat(status.isRollbackOnly()).isFalse();
            return judged;
        });

        assertThat(block).contains(BiosTemplateFirmwareBlock.UNREADABLE_MATERIAL);
    }

    @Test
    @DisplayName("읽을 수 없는 자료: 사유를 묻는 판정도 부른 쪽의 트랜잭션을 그대로 두고 읽을 수 없다는 문장을 낸다")
    void unreadableMaterials_blockReasonInsideCallersTransaction() {
        TransactionTemplate callersTransaction = new TransactionTemplate(transactionManager);

        Optional<String> reason = callersTransaction.execute(status ->
                policy.blockReason(template, template.getValues(), f46, lines -> "값: " + lines));

        assertThat(reason).contains("구울 BIOS 펌웨어(F46)의 BIOS 자료를 읽을 수 없어 값을 확인할 수 없습니다.");
    }
}
