package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.WorkflowDefinition;
import com.zl.d68.workflow.contract.WorkflowNodeContract;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.tool.ToolFailureKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DL 族｜当日交付物的<b>现算</b>生成器（故障分支图＋恢复策略表）。
 *
 * <p><b>为什么由测试写而不是手写</b>：这两份文件里的每个数字都是 {@link RecoveryPolicy}
 * 真跑出来的判定结果。手抄表的失效方式是「代码改了、表没改」——本代第 4 闸的谓词换过一次
 * （{@code redriveExhausted} → {@code runCountExceeded}），若表是手抄的，读者现在看到的
 * 就会是上一版结论。故生成即断言：写完立刻回读自校关键计数与图形闭合性。</p>
 *
 * <p><b>口径声明</b>：8×18＝144 格是<b>在册契约</b>下的生产真实行为；
 * 合成放行层只为证明「机制本身可达 {@code RETRY_REDRIVE}」，两层分开呈现，禁止混读。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("DL 族｜故障分支图与恢复策略表由判定入口现算生成")
class RecoveryDeliverablesTest {

    private static final Path ARCH = Path.of("../../docs/evidence/D68/architecture");

    private static final Path CONTRACTS = Path.of("../../docs/evidence/D68/contracts");

    private static final String STAMP = "2026-12-21";

    /** 判定用的链／跑标识轴值（零原文，与夹具同形）。 */
    private static final String CHAIN = "WFC-" + "d6".repeat(16);

    private static final String RUN = "WFS-" + "8f".repeat(16);

    /** 每格的判定结果，DL-01 落表、DL-02 画图，共用同一次现算，禁两次跑出口径不同的数。 */
    private static final List<Cell> CELLS = new ArrayList<>();

    /** 一格判定结果。 */
    private record Cell(WorkflowNode node, WorkflowFailureCode code, FailureSource source,
                        RecoveryDecision decision) {
    }

    // ==================== DL-01 恢复策略表 ====================

    @Test
    @DisplayName("DL-01 恢复策略表：分区轴＋五闸序＋在册 144 格全量＋合成放行层")
    void recoveryStrategyTable() throws Exception {
        Files.createDirectories(CONTRACTS);
        FailureSource.assertPartitioned();
        RecoveryPolicy production = RecoveryPolicy.standard();
        CELLS.clear();
        for (WorkflowNode node : WorkflowDefinition.NODES) {
            for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
                CELLS.add(new Cell(node, code, FailureSource.of(code), production.decide(
                        RecoveryTestFixtures.context(CHAIN, RUN, 1, code, node,
                                RecoveryTestFixtures.FULL_PATH, 1_000L))));
            }
        }
        assertEquals(8 * 18, CELLS.size(), "统计口径：在册节点数×失败码数（现扫 8×18）");
        List<String> redriven = new ArrayList<>();
        for (Cell c : CELLS) {
            if (c.decision().disposition() == RecoveryDisposition.RETRY_REDRIVE) {
                redriven.add(c.node().name() + "/" + c.code().name());
            }
        }
        assertEquals(List.of(), redriven, "在册契约下出现重驱即本代结论被推翻");

        // 合成放行层：只放开 RETRIEVE 的声明与前缀，证明五闸可全过
        Map<String, String> synthetic = syntheticLayer();
        assertEquals(10, synthetic.size(),
                "统计口径：TOOL_FAILURE(7)＋MODEL_TIMEOUT(3) 的可测码集合");
        assertEquals("RETRY_REDRIVE|REDRIVE_ALLOWED|RUNNING",
                synthetic.get(WorkflowFailureCode.TOOL_TIMEOUT.name()),
                "合成层必须至少放行一枚，否则机制正确性无从证明");

        StringBuilder sb = new StringBuilder();
        sb.append("# D68 恢复策略表\n\n");
        sb.append("> 本件由 `RecoveryDeliverablesTest#DL-01` 现算生成（生成时间轴 ")
                .append(STAMP).append("），判据唯一入口为 `RecoveryPolicy#decide`，零手抄。\n\n");
        sb.append("- 关键常量：重驱上限 = ").append(LoopGuard.CHAIN_REDRIVE_CAP)
                .append("（允许 run 数 = ").append(LoopGuard.CHAIN_REDRIVE_CAP + 1)
                .append("），最坏链步数 = ").append(LoopGuard.chainStepUpperBound(LoopGuard.CHAIN_REDRIVE_CAP))
                .append("，判定闸数 = ").append(RecoveryPolicy.GATE_COUNT)
                .append("，码→失败种类映射枚数 = ").append(RecoveryPolicy.mappedCodeCount()).append("\n");
        sb.append("- 全量格数 = ").append(CELLS.size()).append("（8 节点 × 18 码，逐格真跑）\n\n");

        sb.append("## 1. 分区轴（FailureSource：4 值无重叠全覆盖 18 枚码）\n\n");
        sb.append("| 源族 | 成员码数 | 成员失败码 | 在册命中处置分布（格数） |\n|---|---|---|---|\n");
        for (FailureSource s : FailureSource.values()) {
            List<String> members = new ArrayList<>();
            for (WorkflowFailureCode c : s.codes()) {
                members.add(c.name());
            }
            sb.append("| ").append(s.name()).append(" | ").append(members.size())
                    .append(" | ").append(String.join("／", members)).append(" | ")
                    .append(distribution(s)).append(" |\n");
        }
        sb.append("\n分区自检：成员数合计 = ").append(sumCodes())
                .append("＝在册码数 ").append(WorkflowFailureCode.values().length)
                .append("（`FailureSource.assertPartitioned()` 装配期通过，两两不相交且无遗漏）。\n\n");

        sb.append("## 2. 判定序（五闸，先命中先返回）\n\n");
        sb.append("| 序 | 闸 | 读什么 | 拦下时的理由轴取值 |\n|---|---|---|---|\n");
        sb.append("| 1 | 声明闸 | 节点契约 `repeatability.retryableOn` 是否含本码映射的失败种类"
                + "（在册映射仅 ").append(RecoveryPolicy.mappedCodeCount())
                .append(" 枚，其余码不可重驱） | ")
                .append(RecoveryReason.BLOCKED_BY_RETRYABLE_ON.name()).append(" ／ ")
                .append(RecoveryReason.BLOCKED_BY_KIND_UNMAPPED.name()).append(" |\n");
        sb.append("| 2 | 副作用闸 | 失败点之前的前缀内是否存在 `replaySafe=false` 的节点"
                + "（在册 CONTEXT_LOAD／AUDIT 恒假） | ")
                .append(RecoveryReason.BLOCKED_BY_NODE_REPLAY_UNSAFE.name()).append(" ／ ")
                .append(RecoveryReason.BLOCKED_BY_WRITE_PREFIX.name()).append(" |\n");
        sb.append("| 3 | 预算闸 | 链剩余墙钟是否够再跑一轮 | ")
                .append(RecoveryReason.BLOCKED_BY_CHAIN_BUDGET.name()).append(" |\n");
        sb.append("| 4 | 上限闸 | 本次尝试号是否越出允许 run 数（用 `runCountExceeded`，"
                + "<b>不是</b> `redriveExhausted`） | ")
                .append(RecoveryReason.BLOCKED_BY_ATTEMPT_CAP.name()).append(" |\n");
        sb.append("| 5 | 源族闸 | EVIDENCE_EMPTY→空证据回落；BUSINESS_CONFLICT→转人工 | ")
                .append(RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE.name()).append(" ／ ")
                .append(RecoveryReason.DEFER_BY_BUSINESS_CONFLICT.name()).append(" |\n\n");
        sb.append("闸序是设计结论而非实现巧合：<b>先问能不能重放（1、2 闸＝正确性），"
                + "再问值不值得重放（3、4 闸＝成本），最后按源族决定收口方式（5 闸＝业务语义）</b>。"
                + "把预算与上限放到前面试图掩盖契约缺失，会让台账出现「本可重放却因预算耗尽终止」的误读。\n\n");

        sb.append("## 3. 处置轴与状态轴（4 值 × 8 态，零扩枚）\n\n");
        sb.append("| 处置 | 链是否继续 | 状态轴落点 | 在册 144 格命中 |\n|---|---|---|---|\n");
        for (RecoveryDisposition d : RecoveryDisposition.values()) {
            sb.append("| ").append(d.name()).append(" | ").append(d.chainContinues() ? "是" : "否")
                    .append(" | ").append(d.closingState() == null ? "-" : d.closingState().code())
                    .append(" | ").append(countAll(d)).append(" |\n");
        }
        sb.append("\n| 理由轴（声明序＝判定序） | seq | 阻断态（seq>2） | 在册 144 格命中 |\n|---|---|---|---|\n");
        for (RecoveryReason r : RecoveryReason.values()) {
            sb.append("| ").append(r.name()).append(" | ").append(r.seq())
                    .append(" | ").append(r.blocking() ? "是" : "否")
                    .append(" | ").append(countReason(r)).append(" |\n");
        }
        sb.append("\n**本代实现结论（如实登记，不当作缺陷）**：在册契约下 `RETRY_REDRIVE` 命中 ")
                .append(countAll(RecoveryDisposition.RETRY_REDRIVE))
                .append(" 格。原因两条，均可复核——N1／N2 的 `retryableOn` 为空集；"
                        + "N4 及之后的前缀必含 `replaySafe=false` 的 CONTEXT_LOAD。"
                        + "因此本轮交付的是<b>可证伪的重驱机制＋不可伪造的尝试台账</b>，"
                        + "而非生产放行；放行需 D69 就 `CONTEXT_LOAD` 幂等键或引擎 I1 扩契约另行授权。\n\n");

        sb.append("## 4. 合成放行层（机制可达性，非生产行为）\n\n");
        sb.append("只把 RETRIEVE 换成「`replaySafe=true`＋声明三种可重试种类」并把前缀换成只读三节点，"
                + "对其余 10 枚码逐码现算（`处置｜理由｜状态`）：\n\n");
        sb.append("| 失败码 | 机读判定 |\n|---|---|\n");
        for (Map.Entry<String, String> e : synthetic.entrySet()) {
            sb.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
        }
        sb.append("\n\n## 5. 全量 144 格（在册契约）\n\n");
        sb.append("| 节点 | 失败码 | 源族 | 处置 | 理由 | 收口状态 |\n|---|---|---|---|---|---|\n");
        for (Cell c : CELLS) {
            sb.append("| ").append(c.node().name()).append(" | ").append(c.code().name())
                    .append(" | ").append(c.source().name()).append(" | ")
                    .append(c.decision().disposition().name()).append(" | ")
                    .append(c.decision().reason().name()).append(" | ")
                    .append(c.decision().closingState().code()).append(" |\n");
        }
        String md = sb.toString().replace("\r\n", "\n");
        Path out = CONTRACTS.resolve("recovery-strategy.md");
        Files.writeString(out, md, StandardCharsets.UTF_8);
        String read = Files.readString(out, StandardCharsets.UTF_8);
        assertEquals(md.length(), read.length(), "落盘回读长度必须等长（写与读同源）");
        assertEquals(18, countOf(read, "| " + WorkflowNode.AUTHZ.name() + " |"),
                "统计口径：全量表内 AUTHZ 行数（每节点必须恰 18 格）");
        assertEquals(18, countOf(read, "| " + WorkflowNode.AUDIT.name() + " |"),
                "统计口径：全量表内 AUDIT 行数（含无失败格）");
        assertTrue(read.contains("RETRY_REDRIVE|REDRIVE_ALLOWED|RUNNING"),
                "合成放行层必须留痕，否则读者无法区分「机制不通过」与「契约不授权」");
    }

    // ==================== DL-02 故障分支图 ====================

    @Test
    @DisplayName("DL-02 故障分支图：四源在链上的分叉与收口（graph TD，节点文本半角双引号）")
    void faultBranchGraph() throws Exception {
        Files.createDirectories(ARCH);
        if (CELLS.isEmpty()) {
            recoveryStrategyTable();
        }
        Map<FailureSource, Map<RecoveryDisposition, Integer>> shape =
                new EnumMap<>(FailureSource.class);
        for (FailureSource s : FailureSource.values()) {
            shape.put(s, new LinkedHashMap<>());
        }
        for (Cell c : CELLS) {
            shape.get(c.source()).merge(c.decision().disposition(), 1, Integer::sum);
        }

        List<String> lines = new ArrayList<>();
        lines.add("graph TD");
        lines.add("  REQ[\"一次设备问题请求\"]");
        lines.add("  ENTRY[\"WorkflowRecoveryController.execute 链入口\"]");
        lines.add("  RUN1[\"run1 新 runId 走八节点主链\"]");
        lines.add("  LED[\"ChainAttemptLedger.append 先入账\"]");
        lines.add("  DEC[\"RecoveryPolicy.decide 五闸\"]");
        lines.add("  REQ --> ENTRY --> RUN1 --> LED --> DEC");
        lines.add("  GUARD[\"LoopGuard 上限闸 允许run数="
                + (LoopGuard.CHAIN_REDRIVE_CAP + 1) + " 最坏步数="
                + LoopGuard.chainStepUpperBound(LoopGuard.CHAIN_REDRIVE_CAP) + "\"]");
        lines.add("  DEC --> GUARD");
        lines.add("  GUARD --> STOP[\"越限即 WF_LOOP_GUARD_TRIP 终止\"]");
        List<String> edges = new ArrayList<>();
        List<RecoveryDisposition> closed = new ArrayList<>();
        for (FailureSource s : FailureSource.values()) {
            String sn = "SRC_" + s.name();
            lines.add("  " + sn + "[\"" + s.name() + " 源族 " + s.codes().size() + " 码\"]");
            lines.add("  DEC --> " + sn);
            for (Map.Entry<RecoveryDisposition, Integer> e : shape.get(s).entrySet()) {
                String dn = sn + "_" + e.getKey().name();
                lines.add("  " + dn + "[\"" + e.getKey().name() + " 命中" + e.getValue()
                        + "格 落" + e.getKey().closingState().code() + "\"]");
                lines.add("  " + sn + " --> " + dn);
                closed.add(e.getKey());
                if (!e.getKey().chainContinues()) {
                    edges.add("  " + dn + " --> TERM_" + e.getKey().name());
                }
            }
        }
        // 收口节点按处置去重定义一次：同名节点重复定义在 Mermaid 里合法，
        // 但读者会误以为是两个不同落点，因此节点声明与连线分开。
        for (RecoveryDisposition d : RecoveryDisposition.values()) {
            if (!d.chainContinues() && closed.contains(d)) {
                lines.add("  TERM_" + d.name() + "[\"链收口于 " + d.closingState().code()
                        + "（处置 " + d.name() + "）\"]");
            }
        }
        lines.addAll(edges);
        String graph = String.join("\n", lines);

        // 图形自校（生成即校验，禁把不可渲染的图交出去）
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("graph")) {
                continue;
            }
            int open = t.indexOf('[');
            assertTrue(t.contains("-->") || open >= 0, "行既无节点定义也无连线：" + t);
            if (open >= 0) {
                assertTrue(t.indexOf('[', open + 1) < 0, "一行只允许定义一枚节点：" + t);
                assertTrue(t.indexOf(']') > open && t.indexOf(']') == t.lastIndexOf(']'),
                        "方括号必须恰一对且闭合：" + t);
                assertEquals(2, countOf(t, "\""), "节点文本必须恰一对半角双引号：" + t);
            }
            assertEquals(0, countOf(t, "\"") % 2, "双引号必须成对：" + t);
        }
        assertEquals(0, countOf(graph, "<br"), "节点内禁 HTML 标签");
        assertEquals(0, countOf(graph, "RETRY_REDRIVE"),
                "在册契约下重驱命中 0 格，该分支不得出现在图上（缺分支是结论，不是漏画）");

        StringBuilder sb = new StringBuilder();
        sb.append("# D68 故障分支图\n\n");
        sb.append("> 本件由 `RecoveryDeliverablesTest#DL-02` 现算生成（时间轴 ").append(STAMP)
                .append("）。边上「命中 N 格」取自在册 144 格的判定分布，与 "
                        + "`contracts/recovery-strategy.md` 第 5 节同源同数。\n\n");
        sb.append("```mermaid\n").append(graph).append("\n```\n\n");
        sb.append("## 图上四条不显然的边\n\n");
        sb.append("1. **先入账再决策**（`RUN1 → LED → DEC`）：任何终止结论都先留下库面行。"
                + "顺序反过来时，被上限拦下的那一次不会有任何证据，"
                + "「达到重试上限后终止」就退化成一句口头保证。\n");
        sb.append("2. **`STOP` 是结构性的而非概率性的**：链级 run 数上限只是四层里的最后一层——"
                + "引擎 I1 拒节点重入、引擎步上限（硬取节点表长度，`maxSteps` 为假旋钮）、"
                + "链墙钟预算，任一层单独都能终止。四层不是冗余，是同一结论的多点钉死。\n");
        sb.append("3. **图上没有回边**：`RETRY_REDRIVE` 在册命中 0 格，因此没有 "
                + "`SRC_* --> RUN1` 这条重驱回边。机制上该边存在（见策略件第 4 节的合成放行层），"
                + "生产上它不可达——这是 D69 的入口，不是本轮的缺陷。\n");
        sb.append("4. **处置轴与状态轴解耦**：`DEFER_TO_HUMAN` 的落点是 "
                + RecoveryDisposition.DEFER_TO_HUMAN.closingState().code() + "，不是「等人」态。"
                + "在册 8 态（DEC-04 甲 零扩枚）描述的是<b>这次 run 的执行结果</b>，"
                + "而「工单草稿待审批」属业务态，由 `WorkflowStage.PENDING_APPROVAL` 与工单表承载。"
                + "两者混成一轴会让「run 失败」与「等人批」无法区分——前者要告警，后者是正常流转。\n");
        String md = sb.toString().replace("\r\n", "\n");
        Path out = ARCH.resolve("fault-branch-graph.md");
        Files.writeString(out, md, StandardCharsets.UTF_8);
        String read = Files.readString(out, StandardCharsets.UTF_8);
        assertTrue(read.contains("graph TD"), "只允许 graph TD 形制");
        assertTrue(read.contains("TERM_TERMINATE") && read.contains("TERM_DEFER_TO_HUMAN"),
                "两条主收口边必须在册");
        int fence = read.indexOf("```mermaid");
        String block = read.substring(fence, read.indexOf("```", fence + 10));
        assertFalse(block.contains("RETRY_REDRIVE"),
                "统计口径：代码块内 RETRY_REDRIVE 命中数（在册命中 0 格，图上不得有该节点；"
                        + "正文讨论它是对的，图不能骗人）");
    }

    // ==================== 现算助手 ====================

    /** 合成放行层：只对可测的 10 枚码（TOOL_FAILURE＋MODEL_TIMEOUT）逐码真跑。 */
    private static Map<String, String> syntheticLayer() {
        WorkflowNodeContract open = new WorkflowNodeContract(WorkflowNode.RETRIEVE,
                "RETRIEVE（合成放行形）",
                "com.zl.d68.workflow.failure.RecoveryDeliverablesTest#syntheticLayer",
                List.of(String.class), List.of("probe"), String.class,
                Set.of(com.zl.d68.workflow.model.WorkflowStage.TOOL_OK),
                Set.copyOf(java.util.EnumSet.allOf(WorkflowFailureCode.class)),
                new WorkflowNodeContract.Repeatability(true, List.of(),
                        Set.of(ToolFailureKind.TIMEOUT, ToolFailureKind.UPSTREAM_ERROR,
                                ToolFailureKind.RATE_LIMITED),
                        "合成放行形：只为证明五闸可全过而存在，不参与生产装配（生产恒走 WorkflowContracts::of）"));
        RecoveryPolicy synthetic = new RecoveryPolicy(
                RecoveryTestFixtures.single(WorkflowNode.RETRIEVE, open), LoopGuard.CHAIN_REDRIVE_CAP);
        Map<String, String> out = new LinkedHashMap<>();
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            FailureSource s = FailureSource.of(code);
            if (s == FailureSource.EVIDENCE_EMPTY || s == FailureSource.BUSINESS_CONFLICT) {
                continue;
            }
            out.put(code.name(), synthetic.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                    code, WorkflowNode.RETRIEVE, RecoveryTestFixtures.READ_ONLY_PREFIX, 1_000L))
                    .machineCode());
        }
        return out;
    }

    /** 某源族在册 144 格内的处置分布（现算串）。 */
    private static String distribution(FailureSource s) {
        Map<RecoveryDisposition, Integer> hits = new LinkedHashMap<>();
        for (Cell c : CELLS) {
            if (c.source() == s) {
                hits.merge(c.decision().disposition(), 1, Integer::sum);
            }
        }
        if (hits.isEmpty()) {
            return "0 格（该源族无可测格）";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<RecoveryDisposition, Integer> e : hits.entrySet()) {
            parts.add(e.getKey().name() + "×" + e.getValue());
        }
        return String.join("／", parts);
    }

    private static int sumCodes() {
        int n = 0;
        for (FailureSource s : FailureSource.values()) {
            n += s.codes().size();
        }
        return n;
    }

    private static int countAll(RecoveryDisposition d) {
        int n = 0;
        for (Cell c : CELLS) {
            if (c.decision().disposition() == d) {
                n++;
            }
        }
        return n;
    }

    private static int countReason(RecoveryReason r) {
        int n = 0;
        for (Cell c : CELLS) {
            if (c.decision().reason() == r) {
                n++;
            }
        }
        return n;
    }

    private static int countOf(String haystack, String needle) {
        int n = 0;
        int from = 0;
        while ((from = haystack.indexOf(needle, from)) >= 0) {
            n++;
            from += needle.length();
        }
        return n;
    }
}
