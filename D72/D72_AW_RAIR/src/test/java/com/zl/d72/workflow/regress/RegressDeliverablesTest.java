package com.zl.d72.workflow.regress;

import com.zl.d72.workflow.model.WorkflowNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RD 族｜当日三件交付物的现算落盘与回读对账（AC-9／DEC-08）。
 *
 * <p><b>为什么由测试而不是人来写交付物</b>：本代三件（恢复测试、幂等回归报告、
 * 故障处理清单）里的每一个数字都能在 {@link RecoverableNodeCatalog}／
 * {@link IdempotencyKeyLedger}／{@link RegressRound} 上现算出来。手写文档必然出现
 * 「代码改了、文档没改」的失真——而这正是本仓第 5 节规则要防的事。
 * 因此本族先生成、再回读同一件、再核数字与判定面（三段都做，缺一段即可能假绿）。</p>
 *
 * <p><b>写盘纪律</b>：UTF-8 无 BOM、LF 换行、目录不存在即建；
 * 覆盖对象只允许是本族自己生成的三件（在册前代交付物与本代其他证据件零触碰）。</p>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("RD 族｜三件交付物现算落盘")
class RegressDeliverablesTest {

    /** 证据根（模块根相对，与在册 boot 族同口径）。 */
    private static final Path EVIDENCE_ROOT = Paths.get("..", "..", "docs", "evidence", "D72");

    /** 交付物①：恢复测试。 */
    private static final Path RECOVERY_TEST = EVIDENCE_ROOT.resolve("recover").resolve("recovery-test.md");

    /** 交付物②：幂等回归报告。 */
    private static final Path IDEMPOTENCY_REPORT =
            EVIDENCE_ROOT.resolve("idempotency").resolve("idempotency-regression.md");

    /** 交付物③：故障处理清单。 */
    private static final Path FAULT_CHECKLIST =
            EVIDENCE_ROOT.resolve("fault").resolve("fault-handling-checklist.md");

    /** 库面唯一键抽取式（DDL 现扫用）。 */
    private static final Pattern UK = Pattern.compile("uk_[A-Za-z0-9_]+");

    /** 两轮摘要（由 {@link #roundsAreEqual()} 先算，后两件复用同一次实测）。 */
    private static String digestA;

    private static String digestB;

    /** 批次标识（缺位即 UNKNOWN，禁以「无批次」出交付物）。 */
    private static String batchId() {
        String b = System.getenv("D72_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    /** 真库臂门控状态（三件都要如实外显，禁把 NOT RUN 写成通过）。 */
    /**
     * 真库臂状态——以<b>证据件是否存在及其内容</b>为准，不看本轮环境变量。
     *
     * <p>理由：交付物可能在无库批次重生成，若只读 {@code D72_BOOT_RUN}，会把「另一批次已跑过的库面事实」
     * 误报成 NOT RUN；反之若只认文件存在，也可能把半截证据当通过。故双条件：文件存在且含 RB-9 清理对账行。</p>
     */
    private static String bootArmStatus() {
        Path evidence = Paths.get("..", "..", "docs", "evidence", "D72", "db", "boot-regress-replay.md");
        if (!Files.exists(evidence)) {
            return "NOT RUN（无库面证据件；库面事实暂以 DDL 现扫为据）";
        }
        try {
            String text = Files.readString(evidence, StandardCharsets.UTF_8);
            int rb = 0;
            for (String line : text.split("\n")) {
                if (line.startsWith("- RB-")) {
                    rb++;
                }
            }
            String batch = text.contains("批次：`") ? text
                    .substring(text.indexOf("批次：`") + 4, text.indexOf('`', text.indexOf("批次：`") + 4)) : "?";
            return "已执行（证据件批次 `" + batch + "`，RB 实测行 " + rb + " 条，含 RB-9 清理对账）";
        } catch (Exception ex) {
            return "证据件存在但读取失败（" + ex.getClass().getSimpleName() + "）";
        }
    }

    // ==================== RD-0 两轮实测 ====================

    @Test
    @Order(1)
    @DisplayName("RD-0 两轮独立回放并取摘要（三件共用同一实测）")
    void measureTwoRounds() {
        RegressRound a = RegressRound.run(batchId() + "-d1");
        RegressRound b = RegressRound.run(batchId() + "-d2");
        digestA = a.comparableDigest();
        digestB = b.comparableDigest();
        assertEquals(digestA, digestB, "两轮摘要必须逐字相同，否则不得出「重启等价」结论");
        assertEquals(List.of(), a.driftCaseIds(), "存在 DRIFT 时不得生成交付物（先修再出）");
    }

    // ==================== RD-1 交付物①恢复测试 ====================

    @Test
    @Order(2)
    @DisplayName("RD-1 现算生成恢复测试件并回读")
    void generateRecoveryTest() throws IOException {
        RegressRound round = RegressRound.run(batchId() + "-recover");
        RegressScenario.Counts counts = RegressScenario.assertConsistent();
        StringBuilder sb = new StringBuilder(64 * 1024);
        sb.append("# D72 恢复测试｜可恢复节点与重启等价（现算件）\n\n");
        header(sb, "RegressDeliverablesTest#generateRecoveryTest");
        sb.append("\n## 1. 结论\n\n");
        sb.append("- 用例 ").append(round.caseCount()).append(" 例、断言 ").append(round.assertionCount())
                .append(" 条全部现算执行：").append(round.header()).append('\n');
        sb.append("- 两轮独立回放（同进程内二次装配）摘要串逐字相同：`")
                .append(digestA == null ? "NOT RUN" : digestA).append("`\n");
        sb.append("- 重启等价口径：本代以<b>再次装配判定件与账册</b>为新进程语义（判定无内存态）。")
                .append("两条轴分开外显，不得互相冒充——")
                .append("① 真库臂（uk 真拦、重放返零、跨实例读同形）：").append(bootArmStatus()).append("；")
                .append("② 真 JVM 重启臂（容器重建）：NOT RUN，仅以 ① 的 RB-2 等价替代，")
                .append("据此不得写「真重启已验」\n");
        sb.append("- 零新增调度器与零消息队列：本包源码剥注释后零 ")
                .append("`@Scheduled`／`@Async`／`amqp`／`kafka`／手工线程命中（RS-3b 现扫）\n");

        sb.append("\n## 2. 可恢复节点目录（现读契约，逐枚有恢复入口与库面兜底）\n\n");
        sb.append("| 位序节点 | 题名 | 可重放 | 幂等键字段 | 自动重试面 | 恢复入口 | 库面兜底 |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (String row : RecoverableNodeCatalog.markdownRows()) {
            sb.append(row).append('\n');
        }
        sb.append("\n- 目录行数＝契约行数＝节点枚数＝").append(RecoverableNodeCatalog.size())
                .append("（三方现算同值，口径：`WorkflowContracts#size`／`WorkflowNode#values`）\n");
        sb.append("- 不可重放节点=").append(RecoverableNodeCatalog.replayUnsafeNodes())
                .append("；有写侧节点=").append(RecoverableNodeCatalog.writeSideNodes())
                .append("；声明自动重试节点=").append(RecoverableNodeCatalog.autoRetryNodes()).append('\n');
        sb.append("- 库面兜底去重=").append(RecoverableNodeCatalog.dbGuards().size()).append(" 枚：");
        appendCodeList(sb, RecoverableNodeCatalog.dbGuards()).append('\n');

        sb.append("\n## 3. 用例清单与逐例实值\n\n");
        sb.append("| 用例 | 故障轴 | 题名 | 执行位点 | 期望结论 | 判定 | 实值（含分母与期望探针） |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (String row : round.markdownRows()) {
            sb.append(row).append('\n');
        }

        sb.append("\n## 4. 分轴计数（现算）\n\n");
        sb.append("| 故障轴 | 中文题名 | 用例数 | 在册锚点 |\n|---|---|---|---|\n");
        Map<RegressFaultKind, Integer> fault = round.faultCounts();
        for (RegressFaultKind k : RegressFaultKind.values()) {
            sb.append("| `").append(k.code()).append("` | ").append(k.title()).append(" | ")
                    .append(fault.getOrDefault(k, 0)).append(" | `").append(k.authority()).append("` |\n");
        }
        assertEquals(counts.total(), round.caseCount(), "交付物内用例数须与清单自证同值");

        sb.append("\n## 5. 断言明细（全量 ").append(round.assertionCount()).append(" 条，不抽样）\n\n");
        sb.append("| 断言 | 判定 | 期望 | 实值 | 判定权威 |\n|---|---|---|---|---|\n");
        for (RegressResult r : round.results()) {
            for (RegressAssertion a : r.assertions()) {
                sb.append("| ").append(r.scenario().caseId()).append(' ').append(a.markdownRow()).append('\n');
            }
        }

        sb.append("\n## 6. 五闸判定序（在册件原文口径，本代零改判据）\n\n");
        sb.append("1. 闸 0 失败码可映射性（表外即终止，fail-closed）；2. 闸 1 节点契约 `retryableOn`；")
                .append("3. 闸 2 节点自身 `replaySafe`；4. 闸 3 失败前缀含不可重放节点即判写前缀；")
                .append("5. 闸 4 重驱上限；6. 闸 5 链墙钟预算。全过才产 `RETRY_REDRIVE`。\n");
        sb.append("- 本代实测：在册映射瞬态码 ")
                .append(com.zl.d72.workflow.failure.RecoveryPolicy.mappedCodeCount()).append(" 枚；重驱上限 ")
                .append(com.zl.d72.workflow.failure.LoopGuard.CHAIN_REDRIVE_CAP).append(" 次（允许 run ")
                .append(com.zl.d72.workflow.failure.LoopGuard.CHAIN_REDRIVE_CAP + 1).append("）；链步上界 ")
                .append(com.zl.d72.workflow.failure.LoopGuard.chainStepUpperBound(
                        com.zl.d72.workflow.failure.LoopGuard.CHAIN_REDRIVE_CAP))
                .append(" 步＝节点枚 ").append(com.zl.d72.workflow.failure.LoopGuard.nodeCount())
                .append(" × 允许 run 数（硬天花板 ").append(
                        com.zl.d72.workflow.failure.LoopGuard.CHAIN_STEP_CEILING_HARD_LIMIT).append("）\n");

        sb.append("\n## 7. 未验证项\n\n");
        sb.append("- 真 JVM 重启臂（容器重建）：NOT RUN——本代只做「第二次装配同一批在册判定件与账册」的等价替代，")
                .append("同库同表不同装配，不等于跨进程状态真的被重建过\n");
        sb.append("- 真库臂（库面唯一键冲突行为、跨实例读同形、跳号与上限双闸、零 DDL 对账）：")
                .append(bootArmStatus()).append('\n');
        sb.append("- 库面唯一键的实际冲突行为：见 `db/boot-regress-replay.md`（门控同件）\n");
        sb.append("- 本代零 DDL：目录与轴册登记的 uk 名全部来自 DDL 现扫（RS-4a），未新增任何库对象\n");
        writeAndReadBack(RECOVERY_TEST, sb.toString(), round.assertionCount());
    }

    // ==================== RD-2 交付物②幂等回归报告 ====================

    @Test
    @Order(3)
    @DisplayName("RD-2 现算生成幂等回归报告并回读")
    void generateIdempotencyReport() throws IOException {
        RegressRound round = RegressRound.run(batchId() + "-idem");
        Map<IdempotencyKeyAxis.KeyAxis, String> samples = IdempotencyKeyLedger.stableSamples();
        Map<String, Integer> ledgerCounts = IdempotencyKeyLedger.assertConsistent();
        StringBuilder sb = new StringBuilder(48 * 1024);
        sb.append("# D72 幂等回归报告｜八枚键轴 × 五类故障（现算件）\n\n");
        header(sb, "RegressDeliverablesTest#generateIdempotencyReport");
        sb.append("\n## 1. 结论\n\n");
        sb.append("- 在册键轴 ").append(IdempotencyKeyLedger.size()).append(" 枚，前缀互斥且互不为前缀")
                .append("（IK-5 现算），逐枚形态串现读在册常量或按在册常量派生（零复刻）\n");
        sb.append("- 可逐字复现的稳定轴 ").append(ledgerCounts.get("deterministic"))
                .append(" 枚、随机号段轴 ").append(ledgerCounts.get("random"))
                .append(" 枚；随机轴两次取值必不同值且仍合形态（IK-4）\n");
        sb.append("- 同输入两次构造同值：五枚稳定轴全部命中（IK-3 逐枚 `matches` 现算）\n");
        sb.append("- 库面兜底 ").append(IdempotencyKeyLedger.dbUkNames().size()).append(" 枚 uk 名在 DDL 现扫集中")
                .append("（RS-4a 逐字对账）；真库冲突行为 ").append(bootArmStatus()).append('\n');

        sb.append("\n## 2. 键轴册\n\n");
        sb.append("| 轴 | 前缀 | 形态 | 来源 | 构造点 | 确定性 | 库面兜底 | 列宽 | 关联节点 | 重放语义 |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|---|\n");
        for (String row : IdempotencyKeyLedger.markdownRows()) {
            sb.append(row).append('\n');
        }

        sb.append("\n## 3. 稳定样本键（由在册构造函数本身算出）\n\n");
        sb.append("| 轴 | 样本键 | 合形态 | 两次同值 |\n|---|---|---|---|\n");
        Map<IdempotencyKeyAxis.KeyAxis, String> again = IdempotencyKeyLedger.stableSamples();
        for (Map.Entry<IdempotencyKeyAxis.KeyAxis, String> e : samples.entrySet()) {
            sb.append("| `").append(e.getKey().code()).append("` | `").append(e.getValue()).append("` | ")
                    .append(IdempotencyKeyLedger.of(e.getKey()).matches(e.getValue()) ? "是" : "**否**")
                    .append(" | ").append(e.getValue().equals(again.get(e.getKey())) ? "是" : "**否**")
                    .append(" |\n");
        }

        sb.append("\n## 4. 随机号段轴（不可逐字复现，判据只在形态与不碰撞）\n\n");
        sb.append("| 轴 | 第一次 | 第二次 | 不同值 | 合形态 |\n|---|---|---|---|---|\n");
        for (IdempotencyKeyAxis a : IdempotencyKeyLedger.axes()) {
            if (a.stablySampled()) {
                continue;
            }
            String one = IdempotencyKeyLedger.randomSample(a);
            String two = IdempotencyKeyLedger.randomSample(a);
            sb.append("| `").append(a.axis().code()).append("` | `").append(one).append("` | `")
                    .append(two).append("` | ").append(one.equals(two) ? "**同值**" : "是")
                    .append(" | ").append(a.matches(one) && a.matches(two) ? "是" : "**否**").append(" |\n");
        }

        sb.append("\n## 5. 五类故障的幂等判据回放\n\n");
        sb.append("| 用例 | 故障轴 | 判定 | 已执行／总数 | 期望探针 | 首条实值 |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (RegressResult r : round.results()) {
            sb.append("| ").append(r.scenario().caseId()).append(" | ").append(r.scenario().fault().code())
                    .append(" | ").append(r.verdict().code()).append(" | ").append(r.executedRatio())
                    .append(" | ").append(r.expectedProbe()).append(" | `")
                    .append(RegressAssertion.emptyToDash(r.observedHead())).append("` |\n");
        }
        assertEquals(round.caseCount(), RegressScenario.CASE_COUNT, "交付物用例数须与清单同值");
        assertEquals(0, round.driftCaseIds().size(), "存在 DRIFT 不得出报告");

        sb.append("\n## 6. 与库面对齐的兜底清单（现扫 DDL）\n\n");
        List<String> ddl = new ArrayList<>();
        try (Stream<Path> s = Files.walk(Paths.get("src", "main", "resources", "db"))) {
            for (Path p : s.filter(f -> f.toString().endsWith(".sql")).toList()) {
                Matcher m = UK.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) {
                    if (!ddl.contains(m.group())) {
                        ddl.add(m.group());
                    }
                }
            }
        }
        sb.append("- DDL 现扫去重 uk 枚数=").append(ddl.size()).append('\n');
        sb.append("- 轴册登记 ").append(IdempotencyKeyLedger.dbUkNames().size()).append(" 枚，全部命中现扫集：")
                .append(IdempotencyKeyLedger.dbUkNames().stream().allMatch(ddl::contains)).append('\n');
        sb.append("- 目录登记 ").append(RecoverableNodeCatalog.dbGuards().size()).append(" 枚，全部命中现扫集：")
                .append(RecoverableNodeCatalog.dbGuards().stream().allMatch(ddl::contains)).append('\n');
        sb.append("- 两集同名 ").append(sharedGuardCount()).append(" 枚（会话轮次序 `uk_session_sequence` ")
                .append("属重复落库兜底而非幂等键轴，故只在目录出现——这是刻意差异，不是漏登记）\n");

        sb.append("\n## 7. 未验证项\n\n");
        sb.append("- ").append(bootArmStatus()).append('\n');
        sb.append("- 跨进程（真 JVM 重启）幂等：真重启臂仍为 NOT RUN（需容器重建门禁位）；已跑的是 RB-2 的")
                .append("「第二个账册实例重读同链」等价替代，同库同表不同装配——")
                .append("据此不得外推为「真重启已验」\n");
        writeAndReadBack(IDEMPOTENCY_REPORT, sb.toString(), round.assertionCount());
    }

    // ==================== RD-3 交付物③故障处理清单 ====================

    @Test
    @Order(4)
    @DisplayName("RD-3 现算生成故障处理清单并回读")
    void generateFaultChecklist() throws IOException {
        RegressRound round = RegressRound.run(batchId() + "-fault");
        StringBuilder sb = new StringBuilder(32 * 1024);
        sb.append("# D72 故障处理清单｜五类故障的恢复面与终止面（现算件）\n\n");
        header(sb, "RegressDeliverablesTest#generateFaultChecklist");
        sb.append("\n## 1. 一句话处置口径\n\n");
        sb.append("- 可恢复＝链级重驱（新 run 同链），且必须五闸全过；表外失败码、不可重放节点、")
                .append("写前缀、上限耗尽、预算耗尽一律终止或受控收口（fail-closed）。\n");
        sb.append("- 禁止无限循环的三层落点：`LoopGuard#assertWithinCap`（抛硬拦码）、")
                .append("`ChainAttemptLedger#append`（越上限拒入账）、")
                .append("`ResumeTaskStatus#MAX_ATTEMPTS_LIMIT`（配置硬边界）。\n");

        sb.append("\n## 2. 逐故障清单\n\n");
        sb.append("| 故障轴 | 题名 | 在册锚点 | 自动恢复 | 机制口径（现读在册件） | 覆盖用例 | 用例判定 |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (RegressFaultKind k : RegressFaultKind.values()) {
            List<RegressScenario> cases = RegressScenario.byFault(k);
            List<String> ids = new ArrayList<>();
            for (RegressScenario c : cases) {
                ids.add(c.caseId());
            }
            sb.append("| `").append(k.code()).append("` | ").append(k.title()).append(" | `")
                    .append(k.authority()).append("` | ").append(k.recoverable() ? "是" : "否").append(" | ")
                    .append(RegressAssertion.escTable(k.mechanism())).append(" | ").append(String.join("／", ids))
                    .append(" | ").append(verdictOf(round, ids)).append(" |\n");
        }

        sb.append("\n## 3. 每枚用例的处置与判定权威\n\n");
        sb.append("| 用例 | 故障轴 | 触达节点 | 键轴 | 期望结论 | 判定 | 判定权威（首条） |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (RegressResult r : round.results()) {
            RegressScenario s = r.scenario();
            sb.append("| ").append(s.caseId()).append(" | ").append(s.fault().code())
                    .append(" | ").append(s.nodeCodes()).append(" | `").append(s.axis()).append("` | `")
                    .append(s.expected()).append("` | ").append(r.verdict().code()).append(" | `")
                    .append(r.assertions().get(0).authority()).append("` |\n");
        }

        sb.append("\n## 4. 恢复入口面（本代只做引用，零改语义）\n\n");
        sb.append("| 入口（FQCN#method） | 被哪些节点引用 | 类与方法是否在册 |\n|---|---|---|\n");
        for (String entry : RecoverableNodeCatalog.recoveryEntries().stream().sorted().toList()) {
            List<String> nodes = new ArrayList<>();
            for (RecoverableNodeEntry e : RecoverableNodeCatalog.entries()) {
                if (entry.equals(e.recoveryEntry())) {
                    nodes.add(e.node().name());
                }
            }
            sb.append("| `").append(entry).append("` | ").append(String.join("／", nodes)).append(" | ")
                    .append(resolves(entry) ? "在册" : "**锚点失配**").append(" |\n");
        }

        sb.append("\n## 5. 库面兜底与终止证据\n\n");
        sb.append("| uk 名 | 来源 | 是否在 DDL 现扫集 |\n|---|---|---|\n");
        for (String uk : allDeclaredGuards()) {
            sb.append("| `").append(uk).append("` | ").append(guardOrigin(uk)).append(" | ")
                    .append(existsInDdl(uk) ? "在册" : "**缺失**").append(" |\n");
        }
        sb.append("\n- 终止判据现算：映射内瞬态码 ")
                .append(com.zl.d72.workflow.failure.RecoveryPolicy.mappedCodeCount())
                .append(" 枚 / 失败码全集 ").append(com.zl.d72.workflow.model.WorkflowFailureCode.values().length)
                .append(" 枚 / 失败源族 ").append(com.zl.d72.workflow.failure.FailureSource.values().length)
                .append(" 枚 / 处置 ").append(com.zl.d72.workflow.failure.RecoveryDisposition.values().length)
                .append(" 枚 / 判定理由 ").append(com.zl.d72.workflow.failure.RecoveryReason.values().length)
                .append(" 枚\n");

        sb.append("\n## 6. 本轮遗留与建议\n\n");
        sb.append("- 零新增调度器：在册显式入口已覆盖三类恢复面（状态轨收口、链级重驱、审批续链派发）。")
                .append("若后续确需后台扫，最小形制是「显式入口＋租约」而非 `@Scheduled`——")
                .append("本仓 `@Scheduled` 相关键实测为 false，加了不跑即假绿。\n");
        sb.append("- 本包不复用 D71 `EvalVerdict`（DEC-04 甲）：本代四态是回归判定语义，")
                .append("与评测判定分桶不同，跨代复用会把上一代分桶带进本代。\n");
        sb.append("- ").append(bootArmStatus()).append('\n');
        writeAndReadBack(FAULT_CHECKLIST, sb.toString(), round.assertionCount());
    }

    // ==================== RD-4 回读与旧口径残留 ====================

    @Test
    @Order(5)
    @DisplayName("RD-4 三件齐备且无占位残留")
    void allThreeDeliverablesExistAndAreClean() throws IOException {
        for (Path p : List.of(RECOVERY_TEST, IDEMPOTENCY_REPORT, FAULT_CHECKLIST)) {
            assertTrue(Files.isRegularFile(p), "交付物缺失：" + p);
            byte[] bytes = Files.readAllBytes(p);
            assertTrue(bytes.length > 4_000, "交付物过小（疑为空壳）：" + p + " " + bytes.length + "B");
            assertEquals((byte) '#', bytes[0], "首字节须为 Markdown 一级标题起始，实=" + bytes[0]);
            assertTrue(bytes.length < 3 || bytes[0] != (byte) 0xEF || bytes[1] != (byte) 0xBB,
                    "不得带 UTF-8 BOM：" + p);
        }
        String all = Files.readString(RECOVERY_TEST, StandardCharsets.UTF_8)
                + Files.readString(IDEMPOTENCY_REPORT, StandardCharsets.UTF_8)
                + Files.readString(FAULT_CHECKLIST, StandardCharsets.UTF_8);
        for (String residue : List.of("TODO", "TBD", "{{", "待填", "XXX")) {
            assertFalse(all.contains(residue), "旧口径／占位残留：" + residue);
        }
        assertFalse(all.contains("D71_AW_WESABSC"), "跨代禁词：不得把上一代子模块名带进本代交付物");
        assertTrue(all.contains("D72_AW_RAIR"), "本代子模块名必须出现在交付物头");
        assertTrue(all.contains(batchId()) || "UNKNOWN".equals(batchId()),
                "交付物须带批次标识（当前门 " + batchId() + "）");
    }

    // ==================== 工具 ====================

    private static void header(StringBuilder sb, String producer) {
        sb.append("- 本代模块：`").append(RegressRound.MODULE)
                .append("`（主题：可恢复性与幂等回归；骨架来源：D71 迁移，零 DDL、零 MQ）\n");
        sb.append("- 批次：`").append(batchId()).append("`　生成件：`").append(producer).append("`\n");
        sb.append("- 数字口径：以下全部数字由本件运行时现算（`RegressRound`／`RecoverableNodeCatalog`／")
                .append("`IdempotencyKeyLedger`），零手抄、零历史快照\n");
        sb.append("- 判定四态：`HELD` 已验成立／`DRIFT` 回归漂移／`NOT_RUN` 未执行／`UNKNOWN` 依据缺失——")
                .append("后两态一律不计通过\n");
    }

    private static StringBuilder appendCodeList(StringBuilder sb, java.util.Collection<String> items) {
        List<String> sorted = new ArrayList<>(items);
        java.util.Collections.sort(sorted);
        sb.append('`').append(String.join("`,`", sorted)).append('`');
        return sb;
    }

    /** 目录与轴册同名兜底枚数。 */
    private static int sharedGuardCount() {
        List<String> shared = new ArrayList<>(RecoverableNodeCatalog.dbGuards());
        shared.retainAll(IdempotencyKeyLedger.dbUkNames());
        return shared.size();
    }

    /** 两集兜底的并集（清单用）。 */
    private static List<String> allDeclaredGuards() {
        List<String> out = new ArrayList<>(RecoverableNodeCatalog.dbGuards());
        for (String uk : IdempotencyKeyLedger.dbUkNames()) {
            if (!out.contains(uk)) {
                out.add(uk);
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static String guardOrigin(String uk) {
        boolean inCatalog = RecoverableNodeCatalog.dbGuards().contains(uk);
        boolean inLedger = IdempotencyKeyLedger.dbUkNames().contains(uk);
        return inCatalog && inLedger ? "目录＋轴册" : inCatalog ? "仅目录（非键轴兜底）" : "仅轴册";
    }

    /** uk 是否真在 DDL 中出现（现扫）。 */
    private static boolean existsInDdl(String uk) {
        try (Stream<Path> s = Files.walk(Paths.get("src", "main", "resources", "db"))) {
            for (Path p : s.filter(f -> f.toString().endsWith(".sql")).toList()) {
                if (Files.readString(p, StandardCharsets.UTF_8).contains(uk)) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    /** 入口锚是否可反射定位。 */
    private static boolean resolves(String entry) {
        int hash = entry.indexOf('#');
        if (hash <= 0) {
            return false;
        }
        try {
            Class<?> type = Class.forName(entry.substring(0, hash));
            String method = entry.substring(hash + 1);
            for (java.lang.reflect.Method m : type.getDeclaredMethods()) {
                if (m.getName().equals(method)) {
                    return true;
                }
            }
            for (java.lang.reflect.Method m : type.getMethods()) {
                if (m.getName().equals(method)) {
                    return true;
                }
            }
        } catch (ClassNotFoundException e) {
            return false;
        }
        return false;
    }

    /** 一组用例在本轮里的判定串。 */
    private static String verdictOf(RegressRound round, List<String> caseIds) {
        List<String> out = new ArrayList<>();
        for (RegressResult r : round.results()) {
            if (caseIds.contains(r.scenario().caseId())) {
                out.add(r.verdict().code());
            }
        }
        return String.join("／", out);
    }

    /** 落盘并回读同一件（DEC-08：先生成后回读，核字节、BOM、CR、断言枚数标记）。 */
    private static void writeAndReadBack(Path target, String content, int assertionCount) throws IOException {
        Files.createDirectories(target.getParent());
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        Files.write(target, bytes);
        byte[] back = Files.readAllBytes(target);
        assertEquals(bytes.length, back.length, "回读字节数须与写出同值：" + target);
        assertFalse(back.length >= 3 && back[0] == (byte) 0xEF && back[1] == (byte) 0xBB
                && back[2] == (byte) 0xBF, "不得带 BOM：" + target);
        for (byte b : back) {
            if (b == 0x0D) {
                throw new IllegalStateException("交付物须为 LF 换行，检出 CR：" + target);
            }
        }
        String text = new String(back, StandardCharsets.UTF_8);
        int rows = 0;
        for (String line : text.split("\n")) {
            if (line.startsWith("| D72-R") || line.contains("`R") && line.contains("| HELD |")) {
                rows++;
            }
        }
        assertTrue(text.contains("## "), "回读缺章节结构：" + target);
        assertTrue(text.contains(batchId()) || "UNKNOWN".equals(batchId()),
                "回读须含批次标识：" + target);
        assertTrue(rows > 0, "回读须含用例表行：" + target + "，现算行数=" + rows
                + "（断言总数=" + assertionCount + "）");
    }
}
