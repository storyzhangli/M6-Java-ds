package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 演示臂：六步链七场景全走查（交付物②「演示脚本」的执行侧）。
 *
 * <p>与默认跑族同源不同路：默认族证明"每场景判据成立"；本臂把七场景<b>按演示
 * 叙事顺序</b>各跑一遍，机读行逐枚落
 * {@code ../../docs/temp_docs/D74/demo/stage-acceptance-demo.jsonl}（仓级路径沿
 * 同代 boot 先例 {@code ../../docs/...} 形制，如 {@code WorkflowMainlineBootTest#EVIDENCE}）。
 * 人读演示脚本由该 jsonl 现算生成，禁双头维护。</p>
 *
 * <p>门控沿 {@code D74_ACCEPTANCE_BOOT}：演示件是验收实测的产物，默认跑批零副作用。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
@EnabledIfSystemProperty(named = "D74_ACCEPTANCE_BOOT", matches = "true")
@DisplayName("AC-D 演示臂：七场景六步链走查落机读件")
class DemoSixStageWalkthroughTest {

    /** 演示叙事序（任务书主项目增量的讲述顺序）。 */
    private static final AcceptanceScenario[] SHOW_ORDER = {
            AcceptanceScenario.HAPPY,
            AcceptanceScenario.NO_EVIDENCE,
            AcceptanceScenario.UNAUTHORIZED,
            AcceptanceScenario.TOOL_FAILURE,
            AcceptanceScenario.TIMEOUT,
            AcceptanceScenario.DUPLICATE_EXECUTION,
            AcceptanceScenario.APPROVAL_REJECTED,
    };

    private static final Path DEMO_DIR =
            Path.of("../../docs/temp_docs/D74/demo");

    @Test
    @DisplayName("AC-D01 七场景走查：每场景一次 run，机读行全量落盘且形制合法")
    void walkthrough() throws IOException {
        Files.createDirectories(DEMO_DIR);
        Path jsonl = DEMO_DIR.resolve("stage-acceptance-demo.jsonl");
        List<String> rows = new ArrayList<>();
        for (AcceptanceScenario sc : SHOW_ORDER) {
            StageAcceptanceFixture f = new StageAcceptanceFixture();
            AcceptanceRunReport r;
            try {
                switch (sc) {
                    case UNAUTHORIZED -> {
                        f.signOut();
                        f.mainlineFixture.withoutAuth();
                    }
                    case NO_EVIDENCE -> {
                        f.signInAsAdmin();
                        f.mainlineFixture.withoutHits();
                    }
                    case TOOL_FAILURE -> {
                        f.signInAsAdmin();
                        f.deviceThrows = true;
                    }
                    case TIMEOUT -> {
                        f.signInAsAdmin();
                        f.deviceSleepsForTimeout = true;
                    }
                    default -> f.signInAsAdmin();
                }
                r = f.acceptance.run(sc, f.inputs("demo-" + sc.name().toLowerCase()));
            } finally {
                f.signOut();
            }
            assertNotNull(r.verdict());
            assertEquals(DemoStage.WIDTH, r.stages().size(), sc + " 报告必须六步全量");
            rows.add(r.toMachineRow());
        }
        Files.write(jsonl, rows, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        assertEquals(7, Files.readAllLines(jsonl, StandardCharsets.UTF_8).size(),
                "机读演示件行数=场景数：" + jsonl.toAbsolutePath());
    }
}
