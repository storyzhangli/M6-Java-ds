package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 验收服务 boot 臂（AC-B 系列；真实容器装配兑现，默认关断）。
 *
 * <p><b>门控与先例同形</b>（沿 {@code WorkflowMainlineBootTest} 的 D74_BOOT_RUN 形制）：
 * {@code D74_ACCEPTANCE_BOOT} 经 pom surefire {@code systemPropertyVariables} 桥进
 * fork JVM（S/D235 教训：命令行属性必须经桥，SpringApplicationBuilder.properties
 * 落 defaultProperties 会被 yml 压制）。默认跑批本类整类 Skipped，如实登记。</p>
 *
 * <p><b>兑现主体</b>：{@link AcceptanceConfiguration} 的 ObjectProvider 六件套在
 * 全 app 容器（tool profile，与在册 boot 先例同键位）成环可取；缺件即
 * {@code D74ACC_ASSEMBLY_INCOMPLETE} 启动炸——半装配静默＝验收失真，宁可炸。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
@EnabledIfSystemProperty(named = "D74_ACCEPTANCE_BOOT", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        // 与同代 boot 先例同键位：工具面开（主链/工具/审批 bean 的装配前提），MCP 与真模型关
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        // 本代门控键走容器高层属性源开闸（TestPropertySource 优先级高于 yml，D235 口径）
        "app.workflow.acceptance.enabled=true",
        "logging.level.root=WARN"
})
@Import(AcceptanceBootTest.PgvectorShim.class)
@DisplayName("AC-B 验收服务 boot 臂（默认 Skipped，-Dd74.acceptance.boot=true 开闸）")
class AcceptanceBootTest {

    /**
     * pgvector 域三垫块（沿同代 {@code WorkflowMainlineBootTest.MlBootTestFixture} 形制，
     * S147 教训）：容器链 {@code equipmentChatController → workflowMainline →
     * ragRetrievalService → similarityRetrievalService} 在关 pgvector 时断环。
     * 桩件只为让上下文起得来——本臂判据落在"验收装配环成环可取"，不调用这三枚真件。
     */
    @TestConfiguration
    static class PgvectorShim {

        @Bean
        @Primary
        com.zl.d74.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d74.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d74.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    @Autowired
    WorkflowStageAcceptanceService acceptance;

    @Test
    @DisplayName("AC-B01 门控开：验收服务在全 app 容器成环可取（六件套零缺失）")
    void serviceAssembled() {
        assertNotNull(acceptance, "门控开而 Bean 缺席＝装配环断裂");
    }
}
