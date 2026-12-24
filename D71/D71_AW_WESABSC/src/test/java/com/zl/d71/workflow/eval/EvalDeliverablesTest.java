package com.zl.d71.workflow.eval;

import com.zl.d71.workflow.route.RouteBranch;
import com.zl.d71.workflow.route.RouteGate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ED 族｜当日两件交付物现算与回读自校（D71 代：工作流评测集与业务成功标准）。
 *
 * <p><b>本族证明什么</b>：两件当日交付物（{@code workflow-eval} 数据集件、首轮结果件）
 * <b>全部由现算生成</b>——数字来自同一轮 {@link WorkflowEvalRound}，不是手抄；
 * 写完立刻回读并二次核对（例数、分桶、判据合计、误分类条数、批次标识），
 * 落盘与内存不一致即红。</p>
 *
 * <p><b>为什么必须"先生成后自校"在同一类里</b>：分开两个类会让回读臂读到上一轮的旧文件而假绿。
 * 故本类强制 {@link MethodOrderer.OrderAnnotation}（D70 在册纪律），
 * 且回读断言与生成断言共用同一份 {@code ROUND} 常量。</p>
 *
 * <p><b>误分类清单不写空话</b>：首轮 0 条是实测结果，但"0 条"必须有否证支撑——
 * 本类现场跑变异臂（改错分支／改错终态／改错恢复源），把"改了就一定红"的
 * 三条实证一起落进结果件，否则读者无法区分"没有误分类"与"评不出误分类"。</p>
 *
 * <p><b>统计口径</b>：例数＝{@code Audit.caseCount()} 现算；断言总数＝逐例结果求和；
 * 通过率分母＝已执行例数。件内数字禁手填。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("ED 族｜数据集件与首轮结果件现算、回读与批次对账")
class EvalDeliverablesTest {

    private static final Path DATASET_DOC =
            Path.of("../../docs/evidence/D71/dataset/workflow-eval-dataset.md");

    private static final Path VERIFY_DOC =
            Path.of("../../docs/evidence/D71/verify/workflow-eval-first-round.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 批次标识（由 mvn 侧注入，缺位即记 {@code UNSET} 并落进件内，禁静默补一个）。 */
    private static final String BATCH = batchId();

    /** 数据集与首轮结果共用同一次装载与同一轮回放（禁两侧各算一次）。 */
    private static final WorkflowEvalSuite SUITE = WorkflowEvalSuite.load();

    private static final WorkflowEvalRound ROUND =
            EvalReplayRunner.standard(SUITE.corpus()).round(SUITE.cases());

    /** 否证臂结果（同轮现算，写进首轮结果件作为"评得出错"的实证）。 */
    private static final List<String> FALSIFICATION = falsify();

    private static String batchId() {
        String value = System.getenv("D71_BATCH_ID");
        return value == null || value.isBlank() ? "UNSET" : value.trim();
    }

    // ==================== ED-1 数据集件 ====================

    @Test
    @Order(1)
    @DisplayName("ED-1a 生成 workflow-eval 数据集件（路由表＋24 例清单＋判据册＋覆盖度）")
    void writeDatasetArtifact() throws IOException {
        Files.createDirectories(DATASET_DOC.getParent());
        String text = renderDataset();
        Files.writeString(DATASET_DOC, text, StandardCharsets.UTF_8);
        assertTrue(Files.isRegularFile(DATASET_DOC), "数据集件未落盘：" + DATASET_DOC.toAbsolutePath());
        assertTrue(Files.size(DATASET_DOC) > 4_000,
                "数据集件过小（" + Files.size(DATASET_DOC) + "B），疑被截断");
    }

    @Test
    @Order(2)
    @DisplayName("ED-1b 回读数据集件：例数、分桶、判据合计与内存现算全等")
    void readBackDataset() throws IOException {
        String text = Files.readString(DATASET_DOC, StandardCharsets.UTF_8);
        WorkflowEvalSuite.Audit audit = SUITE.audit();
        assertTrue(text.contains("| 例数 | `" + audit.caseCount() + "` |"),
                "回读不到例数行（现算=" + audit.caseCount() + "）");
        for (EvalCategory category : EvalCategory.ordered()) {
            assertTrue(text.contains("| " + category.name() + " | " + audit.bucketOf(category) + " |"),
                    "分桶行缺失：" + category + "=" + audit.bucketOf(category));
        }
        assertTrue(text.contains("| 判据声明合计 | `" + audit.criterionDeclarations() + "` |"),
                "判据合计行缺失（现算=" + audit.criterionDeclarations() + "）");
        assertTrue(text.contains(BATCH) || "UNSET".equals(BATCH), "件内缺批次标识");
        // 每例一行：行数现扫
        long rows = text.lines().filter(l -> l.startsWith("| WWE-")).count();
        assertEquals(audit.caseCount(), rows, "统计口径：数据集件内样例行数＝例数");
    }

    // ==================== ED-2 首轮结果件 ====================

    @Test
    @Order(3)
    @DisplayName("ED-2a 生成首轮结果件（四态计数＋逐例观测轴＋误分类清单＋否证臂）")
    void writeVerifyArtifact() throws IOException {
        Files.createDirectories(VERIFY_DOC.getParent());
        Files.writeString(VERIFY_DOC, renderVerify(), StandardCharsets.UTF_8);
        assertTrue(Files.isRegularFile(VERIFY_DOC), "结果件未落盘：" + VERIFY_DOC.toAbsolutePath());
        assertTrue(Files.size(VERIFY_DOC) > 4_000,
                "结果件过小（" + Files.size(VERIFY_DOC) + "B），疑被截断");
    }

    @Test
    @Order(4)
    @DisplayName("ED-2b 回读结果件：通过率、断言总数与误分类条数与现算全等")
    void readBackVerify() throws IOException {
        String text = Files.readString(VERIFY_DOC, StandardCharsets.UTF_8);
        assertTrue(text.contains("| 通过率 | `" + ROUND.passRate() + "` |"),
                "回读不到通过率（现算=" + ROUND.passRate() + "）");
        assertTrue(text.contains("| 断言总数 | `" + ROUND.assertionTotal() + "` |"),
                "回读不到断言总数（现算=" + ROUND.assertionTotal() + "）");
        assertTrue(text.contains("| 误分类条数 | `" + ROUND.misclassifications().size() + "` |"),
                "回读不到误分类条数（现算=" + ROUND.misclassifications().size() + "）");
        long rows = text.lines().filter(l -> l.startsWith("| WWE-")).count();
        assertEquals(ROUND.total(), rows, "统计口径：结果件内逐例行数＝例数");
        assertTrue(text.contains("否证臂"), "结果件缺少否证支撑（首轮全绿不可自证）");
        assertEquals(3, FALSIFICATION.size(), "统计口径：否证臂条数");
    }

    @Test
    @Order(5)
    @DisplayName("ED-2c 两件对账：判据合计＝首轮断言总数，且数据集件与结果件同批同源")
    void twoArtifactsReconcile() throws IOException {
        String dataset = Files.readString(DATASET_DOC, StandardCharsets.UTF_8);
        String verify = Files.readString(VERIFY_DOC, StandardCharsets.UTF_8);
        assertEquals(SUITE.audit().criterionDeclarations(), ROUND.assertionTotal(),
                "统计口径：数据集声明判据合计必须等于首轮实建断言数（否则有判据被吞）");
        assertTrue(dataset.contains("| 首轮断言总数 | `" + ROUND.assertionTotal() + "` |"),
                "数据集件未与首轮结果对账");
        assertTrue(verify.contains("`" + SUITE.audit().caseCount() + "` 例"),
                "结果件未声明数据集规模");
        assertTrue(dataset.contains(SUITE.corpus().documentCount() + " 文档")
                        && verify.contains(SUITE.corpus().documentCount() + " 文档"),
                "两件未同引在册语料规模（证据单源）");
        assertTrue(dataset.contains("| 判据声明合计 | `" + SUITE.audit().criterionDeclarations() + "` |"),
                "数据集件缺判据合计行");
    }

    // ==================== ED-3 交付完整性 ====================

    @Test
    @Order(6)
    @DisplayName("ED-3a AC 对照：当日两件齐备，且路由表与判据册同件可查")
    void deliverablesComplete() throws IOException {
        assertTrue(Files.isRegularFile(DATASET_DOC), "当日交付物一缺失");
        assertTrue(Files.isRegularFile(VERIFY_DOC), "当日交付物二缺失");
        String dataset = Files.readString(DATASET_DOC, StandardCharsets.UTF_8);
        for (String section : List.of("## 1. 路由表", "## 2. 样例册", "## 3. 判据册",
                "## 4. 覆盖度", "## 5. 复算方法")) {
            assertTrue(dataset.contains(section), "数据集件缺章节：" + section);
        }
        for (RouteBranch branch : RouteBranch.values()) {
            assertTrue(dataset.contains(branch.name()), "路由表缺分支行：" + branch);
        }
        for (EvalCriterion criterion : EvalCriterion.ordered()) {
            assertTrue(dataset.contains("| " + criterion.name() + " |"),
                    "判据册缺行：" + criterion);
        }
    }

    @Test
    @Order(7)
    @DisplayName("ED-3b 不覆盖前代件：两件均为本代新建路径且零 D67—D70 目录写入")
    void noCrossGenerationWrite() throws IOException {
        String path = DATASET_DOC.toAbsolutePath().normalize().toString().replace('\\', '/');
        assertTrue(path.contains("/docs/evidence/D71/dataset/"), "落点越界：" + path);
        for (String previous : List.of("D67", "D68", "D69", "D70")) {
            assertFalse(path.contains("/" + previous + "/"), "写入前代证据目录：" + previous);
        }
        assertTrue(Files.size(DATASET_DOC) > 0 && Files.size(VERIFY_DOC) > 0);
    }

    // ==================== 渲染 ====================

    private static String renderDataset() {
        WorkflowEvalSuite.Audit audit = SUITE.audit();
        StringBuilder md = new StringBuilder(64_000);
        md.append("# D71 当日交付物一｜workflow-eval 评测数据集（含路由表与判据册）\n\n");
        md.append("> 本件由 `EvalDeliverablesTest` 现算生成，禁止手改数字。\n> 生成时刻：")
                .append(LocalDateTime.now().format(TS)).append("；批次标识：`").append(BATCH)
                .append("`。\n> 数据源单件：`src/main/resources/workflow-eval/workflow-eval.jsonl`")
                .append("（副本数 1，由 ES-3a 现扫）。\n\n");
        md.append("## 0. 规模口径\n\n");
        md.append("| 指标 | 现算值 | 口径 |\n|---|---|---|\n");
        md.append("| 例数 | `").append(audit.caseCount()).append("` | JSONL 行数＝装载例数（EV-1a 对账） |\n");
        md.append("| 最低要求 | `").append(WorkflowEvalSuite.MIN_CASES).append("` | 任务书 AC-1 |\n");
        md.append("| 每类最低 | `").append(WorkflowEvalSuite.MIN_PER_CATEGORY).append("` | 任务书 AC-1 |\n");
        md.append("| 类别枚数 | `").append(EvalCategory.WIDTH).append("` | `EvalCategory` 封闭集 |\n");
        md.append("| 判据枚数 | `").append(EvalCriterion.WIDTH).append("` | `EvalCriterion` 封闭集 |\n");
        md.append("| 判据声明合计 | `").append(audit.criterionDeclarations()).append("` | 逐例 `criteria()` 求和 |\n");
        md.append("| 首轮断言总数 | `").append(ROUND.assertionTotal()).append("` | 回放实建，须与上一行全等 |\n");
        md.append("| 语料规模 | `").append(audit.corpusDocuments()).append(" 文档 / ")
                .append(audit.corpusChunks()).append(" 分块` | 在册 `KnowledgeCorpus`（证据单源，DEC-07 甲） |\n");
        md.append("| 自校缺陷 | `").append(audit.defects().size()).append("` | `WorkflowEvalSuite.audit()` |\n\n");

        md.append("## 1. 路由表（在册判定面的现算快照）\n\n");
        md.append("路由不是本代新增件，本表只登记<b>被评测面覆盖到的路由事实</b>，单源取自 ")
                .append("`IntentRouter`／`RouteGate`／`RouteDecision`（零复刻）。\n\n");
        md.append("| 分支 | 可派发 | 本集样例数 | 放行结论轴 | 拒绝落点（在册拒绝码） |\n|---|---|---|---|---|\n");
        for (RouteBranch branch : RouteBranch.values()) {
            long used = ROUND.results().stream().filter(r -> branch.name().equals(r.axis("branch"))).count();
            String denyCodes = ROUND.results().stream()
                    .filter(r -> branch.name().equals(r.axis("branch")) && "DENIED".equals(r.axis("verdict")))
                    .map(r -> r.axis("failureCode")).reduce((a, b) -> a + "／" + b).orElse("-");
            String passVerdicts = ROUND.results().stream()
                    .filter(r -> branch.name().equals(r.axis("branch")) && !"DENIED".equals(r.axis("verdict")))
                    .map(r -> r.axis("verdict")).distinct().reduce((a, b) -> a + "／" + b).orElse("-");
            md.append("| ").append(branch.name()).append(" | ").append(branch.isExecutable())
                    .append(" | ").append(used).append(" | ").append(passVerdicts)
                    .append(" | ").append(denyCodes).append(" |\n");
        }
        md.append("\n在册拒绝码轴全集（`RouteGate` 唯一出口，DEC-08 甲：零新码）：");
        List<String> axis = new ArrayList<>();
        for (String code : List.of("TOOL_DENIED_CONTEXT", "TOOL_DENIED_SCOPE", "TOOL_DENIED_ROLE",
                "TOOL_SIDE_EFFECT_FORBIDDEN")) {
            if (RouteGate.isOnAxisFailureCode(code)) {
                axis.add(code);
            }
        }
        md.append("`").append(String.join("／", axis)).append("`，轴内校验命中 ")
                .append(axis.size()).append("/4。\n\n");
        md.append("置信闸（`RouteConfidence.of` 在册口径，本件只登记不重算）：")
                .append("top≥4 且 margin≥2 ⇒ `HIGH`；top≥2 且 margin≥1 ⇒ `MEDIUM`；余 ⇒ `LOW`，")
                .append("`LOW` 恒落澄清轨且零派发。\n\n");
        md.append("依据码全集（`RouteDecision` 三工厂产出，禁自由文案）：")
                .append("`").append(String.join("／", EvalReplayRunner.RATIONALE_CODES)).append("`。\n\n");

        md.append("## 2. 样例册（").append(audit.caseCount()).append(" 例）\n\n");
        md.append("列义：`主体`＝`present/admin/scope/write` 四位；`证据`＝`requireHit·minChunks·声明块`；")
                .append("`失败轴`＝恢复轴或审批轴的在册预期。\n\n");
        md.append("| 标识 | 类别 | 话术 | 事实轴 | 主体 | 预期分支 | 置信 | 结论 | 派发 | 拒绝码 | 证据 | 终态 | 判据 |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (WorkflowEvalCase c : SUITE.cases()) {
            String message = c.turn().message().isEmpty() ? "（空串）" : c.turn().message();
            String principal = (c.turn().principal().present() ? "T" : "F")
                    + (c.turn().principal().admin() ? "T" : "F")
                    + (c.turn().principal().deviceScopeOpen() ? "T" : "F")
                    + (c.turn().principal().writeAdmitted() ? "T" : "F");
            String axisText = c.recovery() != null
                    ? "恢复 " + c.recovery().failureCode() + "@" + c.recovery().failedNode()
                            + " 第" + c.recovery().attemptNo() + "次／预算"
                            + c.recovery().budgetRemainedMillis() + "ms"
                    : (c.approval() != null
                            ? "审批 " + c.approval().expectedEvent() + "（" + c.approval().approvalCode() + "）"
                            : "-");
            md.append("| ").append(c.id()).append(" | ").append(c.category().name())
                    .append(" | ").append(message)
                    .append(" | ").append(c.turn().carriesFacts() ? "有" : "无")
                    .append(" | ").append(principal)
                    .append(" | ").append(c.routeAxis().branch().name())
                    .append(" | ").append(c.routeAxis().confidence().name())
                    .append(" | ").append(c.routeAxis().verdict().name())
                    .append(" | ").append(c.routeAxis().dispatched())
                    .append(" | ").append(c.routeAxis().failureCode() == null ? "-"
                            : c.routeAxis().failureCode().name())
                    .append(" | ").append(c.evidence().requireHit() ? "须命中" : "须零命中")
                    .append("·").append(c.evidence().minChunks())
                    .append("·").append(c.evidence().chunkIds().isEmpty() ? "-"
                            : String.join("+", c.evidence().chunkIds()))
                    .append(" | ").append(c.finalState().name())
                    .append(" | ").append(c.criteria().size())
                    .append(" |\n");
            md.append("| ↳ 失败轴 | ").append(axisText).append(" | 匹配词 | ")
                    .append(String.join("＋", c.evidence().queryTerms())).append(" | 依据预期 | ")
                    .append(c.routeAxis().rationaleAny().isEmpty() ? "-"
                            : String.join("/", c.routeAxis().rationaleAny())).append(" |\n");
        }

        md.append("\n## 3. 判据册（业务成功标准的可执行定义）\n\n");
        md.append("`实现落点`一列即\"这条标准由哪个在册件现算\"，全部为真调，无一条只描述不执行（AC-4）。\n\n");
        md.append("| 判据 | 中文 | 核心 | 覆盖例数 | 实现落点 |\n|---|---|---|---|---|\n");
        for (EvalCriterion criterion : EvalCriterion.ordered()) {
            md.append("| ").append(criterion.name()).append(" | ").append(criterion.label())
                    .append(" | ").append(criterion.core() ? "是" : "否")
                    .append(" | ").append(audit.coverageOf(criterion))
                    .append(" | ").append(landingPoint(criterion)).append(" |\n");
        }

        md.append("\n## 4. 覆盖度（现扫）\n\n");
        md.append("### 4.1 类别分桶（AC-1 口径）\n\n");
        md.append("| 类别 | 例数 | 需证据命中 | 需失败轴 | 需审批轴 | 缺例 |\n|---|---|---|---|---|---|\n");
        for (EvalCategory category : EvalCategory.ordered()) {
            md.append("| ").append(category.name()).append(" | ").append(audit.bucketOf(category))
                    .append(" | ").append(category.evidenceRequired() ? "是" : "否")
                    .append(" | ").append(category.needsFailure() ? "是" : "否")
                    .append(" | ").append(category.needsApproval() ? "是" : "否")
                    .append(" | ").append(audit.bucketOf(category) >= WorkflowEvalSuite.MIN_PER_CATEGORY
                            ? "无" : "缺 " + (WorkflowEvalSuite.MIN_PER_CATEGORY - audit.bucketOf(category)))
                    .append(" |\n");
        }
        md.append("\n### 4.2 取值分布\n\n");
        md.append("| 维度 | 取值分布 |\n|---|---|\n");
        md.append("| 类别分桶 | ").append(audit.bucketView()).append(" |\n");
        md.append("| 观测分支 | ").append(distinct("branch")).append(" |\n");
        md.append("| 观测结论轴 | ").append(distinct("verdict")).append(" |\n");
        md.append("| 观测置信 | ").append(distinct("confidence")).append(" |\n");
        md.append("| 恢复处置 | ").append(distinct("recoveryDisposition")).append(" |\n");
        md.append("| 恢复依据 | ").append(distinct("recoveryReason")).append(" |\n");
        md.append("| 审批事件 | ").append(distinct("approvalEvent")).append(" |\n");
        md.append("| 声明终态集 | ").append(ROUND.expectedFinalStates()).append(" |\n");
        md.append("| 观测终态集 | ").append(ROUND.observedFinalStates()).append(" |\n");
        md.append("| 终态可达域 | `CREATED` 可达 ").append(WorkflowEvalSuite.reachableStates().size())
                .append(" 态／在册矩阵合法边 ").append(com.zl.d71.workflow.state.WorkflowStateTransitions
                        .LEGAL_EDGES).append(" 条 |\n");

        md.append("\n## 5. 复算方法（任何人本机可复现）\n\n");
        md.append("```powershell\n");
        md.append("Set-Location -LiteralPath 'E:\\AI\\project\\AI-Learning-two-lp\\M6-Java-ds\\D71\\D71_AW_WESABSC'\n");
        md.append("$env:JAVA_HOME='D:\\SoftwareInstall\\JDK\\JDK21'\n");
        md.append("$env:D71_BATCH_ID='D71-F4-eval-deliverables'\n");
        md.append("& 'D:\\SoftwareInstall\\Apache\\Maven\\apache-maven-3.9.16\\bin\\mvn.cmd' -o -B ");
        md.append("\"-Dtest=EvalCaseContractTest,EvalReplayRunnerTest,EvalStructureTest,EvalDeliverablesTest\" ");
        md.append("\"-Dsurefire.failIfNoSpecifiedTests=false\" test\n```\n\n");
        md.append("纯函数面（无库无模型）亦可单文件复算：`docs/temp_docs/D71/D71GroundProbeRound.java`")
                .append("，其输出与本件 §0／§4 数字同源。\n");
        return md.toString();
    }

    private static String renderVerify() {
        StringBuilder md = new StringBuilder(64_000);
        md.append("# D71 当日交付物二｜workflow-eval 首轮回放结果（含误分类清单）\n\n");
        md.append("> 本件与数据集件同批、同源、同一次回放现算；批次标识 `").append(BATCH)
                .append("`，生成时刻 ").append(LocalDateTime.now().format(TS)).append("。\n> ")
                .append("数据集规模：`").append(SUITE.audit().caseCount()).append("` 例／")
                .append(SUITE.corpus().documentCount()).append(" 文档 ")
                .append(SUITE.corpus().chunkCount()).append(" 分块（在册语料单源）。\n\n");

        md.append("## 0. 首轮口径\n\n| 指标 | 现算值 |\n|---|---|\n");
        md.append("| 四态计数 | `").append(ROUND.verdictCounts()).append("` |\n");
        md.append("| 分桶（总/过/未过/阻塞/未跑） | `").append(ROUND.categoryStats()).append("` |\n");
        md.append("| 通过率 | `").append(ROUND.passRate()).append("` |\n");
        md.append("| 断言总数 | `").append(ROUND.assertionTotal()).append("` |\n");
        md.append("| 未过断言 | `").append(ROUND.assertionFailed()).append("` |\n");
        md.append("| 误分类条数 | `").append(ROUND.misclassifications().size()).append("` |\n");
        md.append("| 判据失败频次 | `").append(ROUND.criterionFails()).append("` |\n");
        md.append("| 观测终态集 | `").append(ROUND.observedFinalStates()).append("` |\n\n");

        md.append("## 1. 逐例观测轴（首轮全量，").append(ROUND.total()).append(" 行）\n\n");
        md.append("| 标识 | 类别 | 判定 | 分支/置信/结论 | 派发 | 拒绝码 | 证据命中 | 恢复（处置/依据/收口/重驱） | ")
                .append("审批（事件/依据/目标态/放行） | 在册终态 | 声明终态 |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (EvalReplayResult r : ROUND.results()) {
            md.append("| ").append(r.caseId()).append(" | ").append(r.category().name())
                    .append(" | ").append(r.verdict().name())
                    .append(" | ").append(r.axis("branch")).append('/').append(r.axis("confidence"))
                    .append('/').append(r.axis("verdict"))
                    .append(" | ").append(r.axis("dispatched"))
                    .append(" | ").append(r.axis("failureCode").isEmpty() ? "-" : r.axis("failureCode"))
                    .append(" | ").append(r.axis("matchedChunks"))
                    .append(" | ").append("-".equals(r.axis("recoveryDisposition")) ? "-"
                            : r.axis("recoveryDisposition") + '/' + r.axis("recoveryReason") + '/'
                                    + r.axis("recoveryClosingState") + '/' + r.axis("recoveryRedrive"))
                    .append(" | ").append("-".equals(r.axis("approvalEvent")) ? "-"
                            : r.axis("approvalEvent") + '/' + r.axis("approvalReason") + '/'
                                    + (r.axis("approvalStateTo").isEmpty() ? "-" : r.axis("approvalStateTo"))
                                    + '/' + r.axis("approvalReleased"))
                    .append(" | ").append(r.axis("observedFinalState"))
                    .append(" | ").append(r.axis("expectedFinalState")).append(" |\n");
        }

        md.append("\n## 2. 误分类清单\n\n");
        if (ROUND.misclassifications().isEmpty()) {
            md.append("首轮实测 **0 条**（口径：逐判据 `预期≠观测` 的断言条数）。")
                    .append("全绿不等于评测失效——支撑证据见 §3 否证臂。\n");
        } else {
            md.append("| 样例 | 类别 | 判据 | 预期 | 观测 |\n|---|---|---|---|---|\n");
            for (String cell : ROUND.misclassifications()) {
                String[] parts = cell.split("\\|");
                md.append("| ").append(parts[0]).append(" | ").append(parts[1]).append(" | ")
                        .append(parts[2]).append(" | ").append(parts[3]).append(" | ")
                        .append(parts[4]).append(" |\n");
            }
        }

        md.append("\n## 3. 否证臂（改了预期就一定红，证明评测不是自评自绿）\n\n");
        md.append("| 变异 | 触发判据 | 结果 |\n|---|---|---|\n");
        for (String row : FALSIFICATION) {
            md.append(row).append('\n');
        }
        md.append("\n否证臂与首轮结果同进程现算（非引用 `EP-5` 的口头结论），")
                .append("变异样例只在内存中构造，**不写回数据集**。\n");

        md.append("\n## 4. 与在册判定面的对账\n\n");
        md.append("| 判定面 | 本代调用点 | 首轮观测到的取值面 |\n|---|---|---|\n");
        md.append("| `IntentRouter#route` | `EvalReplayRunner#replay` | 分支 ").append(distinct("branch"))
                .append("；结论 ").append(distinct("verdict")).append(" |\n");
        md.append("| `RouteGate`（拒绝码轴） | 同上（经路由内部） | 拒绝码 ")
                .append(distinct("failureCode")).append(" |\n");
        md.append("| `RecoveryPolicy#decide` | 同上 | 处置 ").append(distinct("recoveryDisposition"))
                .append("；依据 ").append(distinct("recoveryReason")).append(" |\n");
        md.append("| `ApprovalFlowPolicy#decide` | 同上 | 事件 ").append(distinct("approvalEvent")).append(" |\n");
        md.append("| `WorkflowStateTransitions` | `WorkflowEvalSuite#reachableStates`（BFS） | 可达 ")
                .append(WorkflowEvalSuite.reachableStates().size()).append(" 态、合法边 ")
                .append(com.zl.d71.workflow.state.WorkflowStateTransitions.LEGAL_EDGES).append(" 条 |\n");
        md.append("| `KnowledgeCorpus` | `EvalCorpus#fromClasspath` | ")
                .append(SUITE.corpus().documentCount()).append(" 文档／")
                .append(SUITE.corpus().chunkCount()).append(" 分块（零第二语料副本） |\n");

        md.append("\n## 5. 未验证项与边界\n\n");
        md.append("1. 真库臂（`EvalReplayBootTest`，门控 `D71_BOOT_RUN=true`）：")
                .append(bootArmNote()).append('\n');
        md.append("2. 本件为<b>静态判定面</b>回放结果，不含模型生成质量评测；")
                .append("话术→分支的判定全部由在册打分件现算，零 LLM 参与（DEC-04 甲）。\n");
        md.append("3. 数据集预期值由取地探针在真件上现算后回填（`docs/temp_docs/D71/D71GroundProbe*.java`），")
                .append("故首轮全绿的含义是\"在册行为与业务标准一致\"，不是\"标准写成永真\"。\n");
        md.append("4. run-1 型 `target` 被外部清空的异常根因未定位（已登记遗留，非业务缺陷）；")
                .append("本轮所有基线数字取自 `target` 完整轮。\n");
        return md.toString();
    }

    /** 真库臂状态：本类不判定其结果，只如实登记门控位是否开启。 */
    private static String bootArmNote() {
        boolean enabled = "true".equals(System.getenv("D71_BOOT_RUN"));
        return enabled ? "本轮已开启，结论见测试报告同批行。"
                : "本轮 `D71_BOOT_RUN` 未开启 ⇒ 记 `NOT RUN`（不得描述为通过）。";
    }

    private static String distinct(String key) {
        Set<String> out = new LinkedHashSet<>();
        for (EvalReplayResult r : ROUND.results()) {
            String value = r.axis(key);
            if (!value.isBlank() && !"-".equals(value)) {
                out.add(value);
            }
        }
        return out.isEmpty() ? "无" : "[" + String.join(", ", out) + "]";
    }

    private static String landingPoint(EvalCriterion criterion) {
        return switch (criterion) {
            case ROUTE_BRANCH, ROUTE_CONFIDENCE, ROUTE_VERDICT -> "`IntentRouter#route` 现算";
            case RATIONALE_EXPLAINABLE -> "`RouteDecision#rationale` 在册码集比对";
            case DISPATCH_AUTHORITY -> "`RouteDecision#dispatched` × `RouteBranch#isExecutable`";
            case DENIAL_CODE_ON_AXIS -> "`RouteGate#isOnAxisFailureCode`";
            case EVIDENCE_HIT, EVIDENCE_ABSENT -> "`KnowledgeCorpus`（经 `EvalCorpus`）词面命中集";
            case RECOVERY_DISPOSITION -> "`RecoveryPolicy#decide` 四元组";
            case APPROVAL_REASON_KEPT -> "`ApprovalFlowPolicy#decide` 四元组（理由码 `AP_FLOW_` 前缀）";
            case FINAL_STATE_REACHABLE -> "`WorkflowStateTransitions` 允许域";
            case VERDICT_STATE_COHERENT -> "终态权威分级（恢复→审批→路由）现算值全等";
        };
    }

    /** 否证臂：现场构造变异样例，验证对应判据必红。 */
    private static List<String> falsify() {
        List<String> rows = new ArrayList<>();
        EvalReplayRunner runner = EvalReplayRunner.standard(SUITE.corpus());
        WorkflowEvalCase base = SUITE.cases().get(0);

        WorkflowEvalCase branchFlip = new WorkflowEvalCase(base.id(), base.title(), base.category(),
                base.turn(), new WorkflowEvalCase.RouteExpectation(RouteBranch.DEVICE_STATUS,
                        base.routeAxis().confidence(), base.routeAxis().verdict(),
                        base.routeAxis().dispatched(), null, base.routeAxis().rationaleAny()),
                base.evidence(), base.recovery(), base.approval(), base.finalState(), base.criteria());
        rows.add(falsifyRow("把 " + base.id() + " 预期分支改成 `DEVICE_STATUS`",
                runner.replay(branchFlip), EvalCriterion.ROUTE_BRANCH));

        WorkflowEvalCase stateFlip = new WorkflowEvalCase(base.id(), base.title(), base.category(),
                base.turn(), base.routeAxis(), base.evidence(), base.recovery(), base.approval(),
                com.zl.d71.workflow.state.WorkflowRunState.FAILED, base.criteria());
        rows.add(falsifyRow("把 " + base.id() + " 预期终态改成 `FAILED`",
                runner.replay(stateFlip), EvalCriterion.VERDICT_STATE_COHERENT));

        WorkflowEvalCase hitFlip = new WorkflowEvalCase(base.id(), base.title(), base.category(),
                base.turn(), base.routeAxis(),
                new EvalEvidenceSpec(true, 1, List.of("DOC-NOT-EXIST-999"),
                        List.of("DOC-NOT-EXIST-999-C99"), List.of("不存在的热词")),
                base.recovery(), base.approval(), base.finalState(), base.criteria());
        rows.add(falsifyRow("把 " + base.id() + " 证据块换成不存在块",
                runner.replay(hitFlip), EvalCriterion.EVIDENCE_HIT));
        return rows;
    }

    private static String falsifyRow(String mutation, EvalReplayResult r, EvalCriterion expected) {
        List<String> fired = new ArrayList<>();
        for (EvalReplayResult.Assertion a : r.failedAssertions()) {
            fired.add(a.criterion().name());
        }
        boolean hit = fired.contains(expected.name());
        assertTrue(hit, "否证臂失效：" + mutation + " 未触发 " + expected
                + "（红项=" + fired + "）");
        assertEquals(EvalVerdict.FAIL, r.verdict(), "否证臂未把整例判红：" + mutation);
        return "| " + mutation + " | " + String.join("＋", fired) + " | 整例判 `FAIL`"
                + "（断言 " + r.assertions().size() + " 条中未过 " + r.failedCount() + " 条） |";
    }
}
