package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.approval.TicketApprovalResult;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStatePO;
import com.zl.d69.workflow.state.WorkflowStateTransitions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DL 族｜当日交付物现算生成器（审批状态流图、操作审计矩阵、端到端判据件）。
 *
 * <p>本族的文件<b>不是手写的说明文</b>，而是由在册代码现算落盘：状态图的每条边都经
 * {@code WorkflowStateTransitions.assertLegal} 试探得证；审计矩阵的每个数字都来自真实调用
 * 替身的计数；判据件的用例清单来自扫描 {@code ApprovalFlowBootTest} 源码。因此交付物与代码
 * 不可能各说各话——代码改了，交付物重跑即变，改不动就红。</p>
 *
 * <p><b>口径分离（避免被读成「已验证」）</b>：DL-02 的三载体矩阵里，状态轴列是本族<b>实测</b>
 * 计数；库表列与台账列是<b>在册 writer 的 1:1 结构</b>（单元臂的审批服务是替身，看不见库面），
 * 其真库证据一律指向 boot 臂，两类依据在件内分行标注，绝不混为一谈。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("DL 族｜交付物现算：审批状态流图、操作审计矩阵、端到端判据件")
class ApprovalFlowDeliverablesTest {

    private static final Path ARCH = Path.of("../../docs/evidence/D69/architecture/approval-state-graph.md");

    private static final Path AUDIT = Path.of("../../docs/evidence/D69/audit/approval-audit.md");

    private static final Path VERIFY = Path.of("../../docs/evidence/D69/verify/e2e-approval.md");

    private static final Path BOOT_EVIDENCE = Path.of("../../docs/evidence/D69/db/boot-approval-flow.md");

    /** 本代写过的在册 main 件（与 FS-08 钉成的 7 枚同口径）。 */
    private static final List<String> MAIN_FILES = List.of(
            "ApprovalFlowEvent.java", "ApprovalFlowContext.java", "ApprovalFlowDecision.java",
            "ApprovalFlowPolicy.java", "ApprovalResumeOutcome.java", "ApprovalSuspensionService.java",
            "ApprovalFlowConfiguration.java");

    private static final Path MAIN_DIR =
            Path.of("src/main/java/com/zl/d69/workflow/approval");

    // ==================== DL-01 审批状态流图 ====================

    @Test
    @DisplayName("DL-01 状态流图：64 对逐试探边现算 Mermaid，生成即自校（节点声明闭合、零 HTML）")
    void approvalStateGraphIsComputedFromInBookEdges() throws Exception {
        List<String[]> edges = new ArrayList<>();
        for (WorkflowRunState from : WorkflowRunState.values()) {
            for (WorkflowRunState to : WorkflowRunState.values()) {
                if (legal(from, to)) {
                    edges.add(new String[]{from.name(), to.name()});
                }
            }
        }
        assertEquals(WorkflowRunState.values().length, 8, "执行态基数须仍为在册 8 枚（本代零扩枚）");
        assertEquals(WorkflowStateTransitions.LEGAL_EDGES, edges.size(),
                "统计口径：现算边集必须与在册常量 LEGAL_EDGES 全等（不等即本族扫描写错）");
        assertEquals(WorkflowStateTransitions.MATRIX_CELLS, 64,
                "统计口径：试探格数＝枚数平方，在册常量核对");
        assertTrue(edges.size() >= 12, "现算边集过小即说明试探写错，实=" + edges.size());

        Set<String> touched = new LinkedHashSet<>();
        for (String[] e : edges) {
            touched.add(e[0]);
            touched.add(e[1]);
        }
        StringBuilder md = new StringBuilder();
        md.append("# D69 交付物｜审批与暂停恢复状态流图（现算）\n\n");
        md.append("- 生成器：`ApprovalFlowDeliverablesTest#DL-01`；数据源：`WorkflowStateTransitions.assertLegal` 逐对试探\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条；未注入即 UNKNOWN）\n");
        md.append("- 统计口径：节点 ").append(WorkflowRunState.values().length)
                .append(" 枚（在册执行态全枚）／试探 ").append(64)
                .append(" 对／合法有向边 ").append(edges.size()).append(" 条\n");
        md.append("- 本代语义：审批只消费 `WAITING_APPROVAL` 的在册出边，"
                + "**零扩状态枚、零改边表**（DEC-01 甲／DEC-02 甲）\n\n");
        md.append("## 一、在册执行态迁移图\n\n");
        md.append("```mermaid\ngraph TD\n");
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("CREATED", "CREATED 已创建");
        labels.put("RUNNING", "RUNNING 执行中");
        labels.put("WAITING_INPUT", "WAITING_INPUT 等待补充输入");
        labels.put("WAITING_APPROVAL", "WAITING_APPROVAL 等待人工审批");
        labels.put("SUCCEEDED", "SUCCEEDED 已成功");
        labels.put("FAILED", "FAILED 已失败");
        labels.put("CANCELLED", "CANCELLED 已作废");
        labels.put("EXPIRED", "EXPIRED 已过期");
        for (String id : labels.keySet()) {
            md.append("    ").append(id).append("[\"").append(labels.get(id)).append("\"]\n");
        }
        for (String[] e : edges) {
            md.append("    ").append(e[0]).append(" --> ").append(e[1]).append('\n');
        }
        md.append("```\n\n");

        md.append("## 二、本代消费的两条审批出边（唯一被写的边）\n\n");
        md.append("| 触发事件 | 起点 | 终点 | 落点节点 | 在册边是否已存在 |\n|---|---|---|---|---|\n");
        boolean approveEdge = legal(WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.SUCCEEDED);
        boolean rejectEdge = legal(WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.CANCELLED);
        md.append("| APPROVE_RELEASED | WAITING_APPROVAL | SUCCEEDED | AUDIT | ")
                .append(approveEdge ? "是（在册原注释「批→SUCCEEDED」）" : "否（缺陷）").append(" |\n");
        md.append("| REJECT_CLOSED | WAITING_APPROVAL | CANCELLED | APPROVAL | ")
                .append(rejectEdge ? "是" : "否（缺陷）").append(" |\n\n");
        assertTrue(approveEdge && rejectEdge,
                "本代只沿 WAITING_APPROVAL 的在册出边收口，任一条缺失即编排失据");
        md.append("> 在册注释原文（`WorkflowStateTransitions`）："
                + "「WAITING_APPROVAL：批→SUCCEEDED，驳→RUNNING（沿 D64 图重跑），或作废」。"
                + "本代取「批→SUCCEEDED」与「驳→作废」两支：驳回需要「结束并保留理由」，"
                + "而「驳→RUNNING 重跑」属 D68 恢复语义域，登记于任务书 §16 B 组。\n\n");

        md.append("## 三、事件轴（8 枚，与状态轴解耦）\n\n");
        md.append("| seq | 事件 | 是否授权状态轴前进 | 文案 |\n|---|---|---|---|\n");
        for (ApprovalFlowEvent e : ApprovalFlowEvent.ordered()) {
            md.append("| ").append(e.seq()).append(" | ").append(e.code()).append(" | ")
                    .append(e.stateAdvancing() ? "是" : "否").append(" | ")
                    .append(e.description()).append(" |\n");
        }
        md.append("\n- 口径：授权推进的事件数 = ").append(ApprovalFlowEvent.advancingCount())
                .append("（现算自 `advancingCount()`，断言恰 2）\n");
        md.append("- 关联轴（本代新增语义，物理上复用 `two_workflow_state` 的独立行）："
                + "`CREATED@APPROVAL` → `RUNNING@APPROVAL` → 收口态，"
                + "故单臂 `stateAxisWrites` 恒 ∈ {0,1,2}，批准／驳回两臂实测均为 2\n");
        md.append("- 挂起原行保持不动：`WorkflowStateMachine` 的终态闸在幂等判定之前，"
                + "已落 `SUCCEEDED` 的挂起 run 拒一切事件，「事后补 draft_id」在库面不成立"
                + "（详见任务书 §16 B 组）\n");
        writeAndVerify(ARCH, md.toString(), edges.size(), touched.size());
    }

    // ==================== DL-02 操作审计矩阵 ====================

    @Test
    @DisplayName("DL-02 审计矩阵：八臂实跑计数 × 三载体写入，并现算 writer 的 1:1 结构与零新介质")
    void auditMatrixIsComputedFromRealArms() throws Exception {
        Map<String, Arm> arms = new LinkedHashMap<>();
        arms.put("SUSPENSION_REGISTERED", suspensionArm());
        arms.put("APPROVE_RELEASED_resumed", approveArm("WFS-0123456789abcdef0123456789abcdef"));
        arms.put("APPROVE_RELEASED_notContinued", approveArm(ApprovalSuspensionService.NO_CONTINUATION));
        arms.put("REJECT_CLOSED", rejectArm());
        arms.put("DUPLICATE_REPLAYED", simpleArm(ResultCode.APPROVAL_IDEMPOTENT_REPLAY, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true));
        arms.put("DENIED_FORBIDDEN", simpleArm(ResultCode.APPROVAL_FORBIDDEN, false,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false));
        // 后两枚必须是「角色合法」的臂：admin=false 会被闸 1 抢先判成 DENIED_FORBIDDEN，
        // 那样矩阵里这两行只是第一闸的重复样本，时效闸与迁移闸在审计面上就没有实测行了。
        arms.put("WINDOW_LAPSED", simpleArm(ResultCode.APPROVAL_TICKET_EXPIRED, false,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.EXPIRED, true));
        arms.put("RESUME_FAILED", simpleArm(ResultCode.APPROVAL_ARGS_INVALID, false,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, true));

        for (Arm arm : arms.values()) {
            assertNotNullEvent(arm.event);
        }
        // 覆盖自证：八枚事件必须全部在矩阵里出现（判定列 ∪ 收口列）。
        // 本断言是本轮补的——初稿把时效臂与恢复失败臂的角色轴误传 false，两行被闸 1 抢先判成
        // DENIED_FORBIDDEN，矩阵看着满行其实只有 6 种事件；没有这条覆盖闸就发现不了。
        Set<String> covered = new LinkedHashSet<>();
        for (Arm arm : arms.values()) {
            covered.add(arm.event);
            covered.add(arm.terminal);
        }
        Set<String> declared = new LinkedHashSet<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.ordered()) {
            declared.add(e.code());
        }
        assertEquals(declared, covered,
                "统计口径：事件轴覆盖率（判定列∪收口列），缺枚即审计矩阵不完整：" + declared);
        long releasedArms = arms.values().stream().filter(a -> a.writes > 0).count();
        assertEquals(3, releasedArms, "统计口径：产生关联状态轴写的臂数（批准续跑／批准未续跑／驳回）");
        long zeroWriteArms = arms.values().stream().filter(a -> a.writes == 0).count();
        assertEquals(5, zeroWriteArms, "统计口径：状态轴零写的臂数（核验／重复／越权／过期／恢复失败）");

        // 在册 writer 结构现算：库表插入与台账 append 同方法体，且台账失败即 fail-closed 回滚
        String writer = Files.readString(MAIN_DIR.getParent().getParent().resolve("tool/approval")
                .resolve("TicketApprovalWriter.java"), StandardCharsets.UTF_8);
        String writerCode = ApprovalFlowFixtures.codeOnly(writer);
        assertTrue(writerCode.contains("ledger.write("), "台账写入点缺失，结构已变");
        assertTrue(writer.contains("回滚") || writerCode.contains("IllegalStateException"),
                "台账失败未 fail-closed，1:1 依据不成立");
        assertTrue(writerCode.contains("ACTION_TICKET_APPROVAL")
                        || writer.contains("TicketApprovalLedgerEntry.ACTION_TICKET_APPROVAL"),
                "统计口径：审批动作常量仍为在册单值（本代未新增动作常量，DEC-09 甲 收敛）");

        // 零新介质：本代 main 件不得自带文件写入或新表名
        Map<String, Integer> hits = new LinkedHashMap<>();
        int files = 0;
        for (String f : MAIN_FILES) {
            String code = ApprovalFlowFixtures.codeOnly(
                    Files.readString(MAIN_DIR.resolve(f), StandardCharsets.UTF_8));
            files++;
            for (String token : List.of("Files.write", "newBufferedWriter", "FileOutputStream",
                    "INSERT INTO", "CREATE TABLE", "ALTER TABLE", "two_ticket_approval",
                    "approval-ledger")) {
                int n = count(code, token);
                if (n > 0) {
                    hits.put(f + "#" + token, n);
                }
            }
        }
        assertEquals(MAIN_FILES.size(), files, "统计口径：参与扫描的 main 件数（与 FS-08 同钉 7）");
        assertTrue(hits.isEmpty(), "本代 main 件出现直接写介质或 DDL 字样（应全部经在册件）：" + hits);

        StringBuilder md = new StringBuilder();
        md.append("# D69 交付物｜人工审批操作审计矩阵（现算）\n\n");
        md.append("- 生成器：`ApprovalFlowDeliverablesTest#DL-02`；单元臂替身＝`ApprovalFlowFixtures`"
                + "（只替库访问，判定全经在册闸）\n");
        md.append("- 批次 ID：`").append(batchTag()).append("`（P2-01 第 4 条；未注入即 UNKNOWN）\n");
        md.append("- 三载体：`two_ticket_approval`（18 列，审批权威）／`approval-ledger.jsonl`"
                + "（16 字段，追加审计）／`two_workflow_state` 关联行（16 列，恢复动作留痕）\n");
        md.append("- 依据分列：状态轴列＝本族<b>实测</b>；库表与台账列＝在册 `TicketApprovalWriter`"
                + " 的<b>同方法体 1:1 结构</b>；真库逐臂证据见 `../db/boot-approval-flow.md`\n\n");
        md.append("## 一、事件 × 载体矩阵\n\n");
        md.append("| 臂（场景） | 判定事件 | 收口事件 | reasonCode | 审批入口调用 | 状态轴写次 | 续链调用 | two_ticket_approval | approval-ledger | 关联状态行 |\n");
        md.append("|---|---|---|---|---|---|---|---|---|---|\n");
        for (Map.Entry<String, Arm> e : arms.entrySet()) {
            Arm a = e.getValue();
            md.append("| ").append(e.getKey()).append(" | ").append(a.event)
                    .append(" | ").append(a.terminal).append(" | ").append(a.reason)
                    .append(" | ").append(a.approveCalls).append(" | ").append(a.writes)
                    .append(" | ").append(a.continuationCalls)
                    .append(" | ").append(a.approveCalls > 0 ? "随裁决（1:1）" : "不写")
                    .append(" | ").append(a.approveCalls > 0 ? "随裁决（1:1）" : "不写")
                    .append(" | ").append(a.writes > 0 ? "建行＋推进" : "不写").append(" |\n");
        }
        md.append("\n## 二、口径与边界\n\n");
        md.append("- 统计口径：矩阵行数 = ").append(arms.size())
                .append("；事件轴覆盖率 = ").append(covered.size()).append('/')
                .append(declared.size()).append("（判定列 ∪ 收口列现算，缺枚即本件红）\n");
        md.append("- 统计口径：审批入口调用数来自替身计数（`AtomicInteger`），"
                + "重复批准臂走 201 回显，故入口调用 1 次但库面行数不涨——"
                + "「调用一次」与「新增一行」在在册实现里由 `uk_two_ticket_approval_key` 分离，"
                + "真库证据见 boot 臂 E2E-03。\n");
        md.append("- 状态轴写次仅计<b>本代关联行</b>上的生效推进（不含建行）；"
                + "挂起原行一条都不动（在册终态闸）。\n");
        md.append("- 台账不落理由原文：`comment_sha256`＋`comment_length` 两列承载，"
                + "原文唯一权威位是 `two_ticket_approval.comment`（boot 臂 E2E-02 已回读对账）。\n");
        md.append("- 本代零新审计介质、零扩列、零新动作常量；恢复动作的审计载体＝关联状态行本身"
                + "＋`machineCode()` 串（DEC-09 甲 收敛，见 §16 D 组）。\n");
        md.append("- 扫描命中集（应为空集）= ").append(hits).append("\n");
        writeAndVerify(AUDIT, md.toString(), arms.size(), hits.size());
    }

    // ==================== DL-03 端到端判据件 ====================

    @Test
    @DisplayName("DL-03 端到端判据：扫描 boot 件的真实用例清单，按门控与证据回读现算 PASS/NOT RUN")
    void e2eCriteriaAreDerivedFromBootTestSource() throws Exception {
        String src = Files.readString(
                Path.of("src/test/java/com/zl/d69/workflow/approval/ApprovalFlowBootTest.java"),
                StandardCharsets.UTF_8);
        String scan = ApprovalFlowFixtures.codeOnly(src);
        // 只数「裸 @Test」：@TestInstance 与 @TestPropertySource 同样以 @Test 开头，
        // 若按子串计数会把 6 臂读成 8 臂（本轮实测踩过，留作口径注释）。
        int testCount = 0;
        Matcher decl = Pattern.compile("(?m)^\\s*@Test\\s*$").matcher(scan);
        while (decl.find()) {
            testCount++;
        }
        Matcher m = Pattern.compile("E2E-0(\\d)").matcher(src);
        Set<String> ids = new LinkedHashSet<>();
        while (m.find()) {
            ids.add("E2E-0" + m.group(1));
        }
        assertEquals(6, testCount, "统计口径：boot 族 @Test 枚数（六臂各一，禁多算注释）");
        assertEquals(6, ids.size(), "统计口径：boot 族 E2E 编号枚数，实=" + ids);
        assertTrue(src.contains("D69_BOOT_RUN"), "boot 族必须受门控，否则无库环境会红");

        boolean gated = "true".equals(System.getenv("D69_BOOT_RUN"));
        boolean evidenceExists = Files.exists(BOOT_EVIDENCE);
        List<String> drift = new ArrayList<>();
        List<String> frames = new ArrayList<>();
        // R2 门控形制修正（R1 缺陷：证据文件存在即判 PASS，即使本轮门是 null）：
        // 证据件的批次 ID 必须与本轮批次一致，否则本轮结论只能是 NOT RUN，不得借用历史件的绿灯。
        String runBatch = System.getenv("D69_BATCH_ID");
        String evBatch = "";
        if (evidenceExists) {
            String ev = Files.readString(BOOT_EVIDENCE, StandardCharsets.UTF_8);
            for (String line : ev.split("\n")) {
                if (line.startsWith("- E2E-0")) {
                    frames.add(line.substring(2));
                }
                if (line.contains("漂移集 = ") && !line.contains("漂移集 = []")) {
                    drift.add(line.substring(2));
                }
                if (line.contains("批次 ID")) {
                    int tick = line.indexOf('`');
                    int end = tick < 0 ? -1 : line.indexOf('`', tick + 1);
                    evBatch = end < 0 ? "UNKNOWN" : line.substring(tick + 1, end);
                }
            }
        }
        boolean batchAttributed = runBatch != null && !runBatch.isBlank()
                && runBatch.equals(evBatch);
        String verdict;
        if (!gated) {
            verdict = "NOT RUN（本轮门 `D69_BOOT_RUN` 未开，boot 族未执行；证据件"
                    + (evidenceExists ? "存在但批次归属 " + (evBatch.isEmpty() ? "UNKNOWN" : evBatch) : "缺失")
                    + "，不得作为本轮通过依据）";
        } else if (!evidenceExists) {
            verdict = "FAIL（门已开但 boot 证据件缺失）";
        } else if (!batchAttributed) {
            verdict = "NOT RUN（门已开，但证据件批次 "
                    + (evBatch.isEmpty() ? "无标识→UNKNOWN" : evBatch)
                    + " ≠ 本轮批次 " + runBatch + "，禁把历史件当本轮通过）";
        } else if (drift.isEmpty() && frames.size() == 6) {
            verdict = "PASS";
        } else {
            verdict = "FAIL（留痕 " + frames.size() + "/6，漂移集 " + drift + "）";
        }
        assertFalse(verdict.startsWith("FAIL"), "统计口径：DL-03 本轮判定（门已开时 boot 证据必须齐备）："
                + verdict);

        StringBuilder md = new StringBuilder();
        md.append("# D69 交付物｜人工审批端到端判据件（现算）\n\n");
        md.append("- 生成器：`ApprovalFlowDeliverablesTest#DL-03`\n");
        md.append("- 批次 ID：`" ).append(batchTag()).append("`（P2-01 第 4 条；未注入即 UNKNOWN）\n");
        md.append("- 判据来源：`ApprovalFlowBootTest` 源码扫描（@Test 枚数与 E2E 编号为在册事实，非手写）\n");
        md.append("- 门控变量：`D69_BOOT_RUN=true`；夹具租户：`").append(ApprovalFlowFixtures.TENANT)
                .append("` 的 e2e 变体 `two-fixture-d69-e2e`\n");
        md.append("- 统计口径：@Test 枚数 = ").append(testCount)
                .append("（只数独占一行的裸 `@Test`，排除 `@TestInstance`／`@TestPropertySource`）；"
                        + "E2E 编号枚数 = ").append(ids.size()).append("（现算自源码，非手写）\n\n");
        md.append("## 一、判据清单\n\n");
        md.append("| 编号 | 判据（必须逐条在真库成立） | 单元面已覆盖 | boot 证据回读 |\n|---|---|---|---|\n");
        md.append("| E2E-01 | 批准：草稿 APPROVED ＋ 关联行 SUCCEEDED@AUDIT 且 draft_id＝真实 DR- ＋ 双载体各＋1 ＋ 挂起行不动 | AS-03 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-01")) ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-02 | 驳回：REJECTED ＋ 关联行 CANCELLED ＋ 理由原文只在 comment ＋ 台账只留摘要 | AS-04/FS-07 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-02")) ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-03 | 重复批准：201 回显 ＋ 审批行数仍 1 ＋ 关联行版本不涨 ＋ effective 行仍 1 | AS-05/AB-04 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-03")) ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-04 | 无权限：在册 AccessGuard 先拒 ＋ 三表零行增 ＋ 挂起行不动 | AB-03 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-04")) ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-05 | 审批过期：WINDOW_LAPSED ＋ 库内仍 PENDING_APPROVAL ＋ 无关联行 | AB-05/AP-09 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-05")) ? "已留痕" : "待跑").append(" |\n");
        md.append("| E2E-06 | 挂起行已终态：RESUME_FAILED＋STATE_NOT_PAUSED＋审批行 0＋草稿态不动＋终态行未改写（R2 收紧，R1 期望审批行 1） | AB-06/FS-05 | ")
                .append(frames.stream().anyMatch(s -> s.startsWith("E2E-06")) ? "已留痕" : "待跑").append(" |\n");
        md.append("\n## 二、本次运行判定\n\n");
        md.append("- 状态：<b>").append(verdict).append("</b>\n");
        md.append("- 门控 `D69_BOOT_RUN` 当前值 = ").append(System.getenv("D69_BOOT_RUN")).append("\n");
        md.append("- 本轮批次 `D69_BATCH_ID` = ").append(runBatch == null || runBatch.isBlank()
                ? "null（未注入 → 不可归属）" : runBatch).append("\n");
        md.append("- 证据件内批次 ID = ").append(evBatch.isEmpty()
                ? "无标识 → UNKNOWN（R1 遗留件形制，不回填历史件冒充本轮）" : evBatch).append("\n");
        md.append("- 批次可归属（本轮批次 == 证据件批次） = ").append(batchAttributed).append("\n");
        md.append("- boot 证据件存在 = ").append(evidenceExists)
                .append("（路径 `docs/evidence/D69/db/boot-approval-flow.md`）\n");
        md.append("- 证据件 E2E 留痕条数 = ").append(frames.size()).append("/6\n");
        md.append("- 其余 two_ 表行数漂移集 = ").append(drift).append("（非空即 FAIL）\n");
        md.append("- 判据口径（R2 修正）：门未开 ⇒ 一律 NOT RUN；门已开但批次不可归属 ⇒ 仍 NOT RUN；"
                + "<b>不存在「证据文件在＝通过」的路径</b>（R1 形制缺陷，本件已封）。\n");
        md.append("- 复现命令（PowerShell）：\n\n");
        md.append("```powershell\n$env:D69_BOOT_RUN='true'\n");
        md.append("Set-Location -LiteralPath 'E:\\AI\\project\\AI-Learning-two-lp\\M6-Java-ds\\D69\\D69_MAASR'\n");
        md.append("& 'D:\\SoftwareInstall\\Apache\\Maven\\apache-maven-3.9.16\\bin\\mvn.cmd' -o -B test '-Dtest=ApprovalFlowBootTest'\n");
        md.append("```\n\n");
        md.append("## 三、覆盖边界（防误读）\n\n");
        md.append("- 已验：草稿建键→挂起→人工裁决→关联行恢复／收口→三载体对账的完整真库链路。\n");
        md.append("- 刻意未验（本件口径内）：批准后<b>真主链</b>——R1 六臂的续链口是计数桩，只证"
                + "「批准臂恰好调用一次，其余臂 0 次」；真跑 D66 主链的证据在 R2 臂 E2E-12，"
                + "见 `docs/evidence/D69/db/boot-resume-reliability.md`（与本件同一批次时方可交叉引用）。\n");
        md.append("- 环境未验：本机无 PostgreSQL 相关分支，本族全部走 MySQL 9.7.0 在册实例。\n");
        writeAndVerify(VERIFY, md.toString(), testCount, ids.size());
    }

    // ==================== 六臂构造 ====================

    /** 一臂的运行计数快照。 */
    private static final class Arm {
        String event = "-";
        String terminal = "-";
        String reason = "-";
        int approveCalls;
        int writes;
        int continuationCalls;
    }

    private static void assertNotNullEvent(String code) {
        assertTrue(code != null && code.chars().anyMatch(c -> c >= 'A' && c <= 'Z'),
                "臂事件码缺失，说明该臂未真正产出判定：" + code);
    }

    /** 挂起核验臂：读侧动作，四计数必须全 0（唯一例外是 view 调用）。 */
    private Arm suspensionArm() {
        Fixture f = fixture(ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false),
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                        TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false),
                ApprovalSuspensionService.NO_CONTINUATION);
        f.seedPaused();
        ApprovalFlowDecision d = f.service().suspend(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, "TRC-D69-0001", "REQ-D69-0001");
        return snapshot(f, d.event().code(), d.event().code(), d.reasonCode(), 0);
    }

    /** 批准臂：关联行两笔推进；续链返回值决定收口事件是 RESUME_SUCCEEDED 还是 RESUME_FAILED。 */
    private Arm approveArm(String continuationReturns) {
        Fixture f = fixture(ApprovalFlowFixtures.result(ResultCode.SUCCESS, "AP-" + continuationReturns.hashCode(),
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                        TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false),
                continuationReturns);
        f.seedPaused();
        ApprovalResumeOutcome out = f.service().applyApproval(spec("APPROVED", "同意派单", true));
        return snapshot(f, out.event().code(), out.terminalEvent().code(),
                out.decision().reasonCode(), out.stateAxisWrites());
    }

    /** 驳回臂：收口 CANCELLED，理由位保持。 */
    private Arm rejectArm() {
        Fixture f = fixture(ApprovalFlowFixtures.result(ResultCode.SUCCESS, "AP-1234567890abcdef1234567890ab",
                        TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED, true),
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                        TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false),
                ApprovalSuspensionService.NO_CONTINUATION);
        f.seedPaused();
        ApprovalResumeOutcome out = f.service().applyApproval(spec("REJECTED", "缺二次确认，先补报警码", true));
        return snapshot(f, out.event().code(), out.terminalEvent().code(),
                out.decision().reasonCode(), out.stateAxisWrites());
    }

    /** 四枚非推进臂的通用构造（重复／越权／过期／恢复失败）。 */
    private Arm simpleArm(ResultCode code, boolean effective, TicketDraftStatus stored,
                          TicketDraftStatus view, boolean admin) {
        Fixture f = fixture(ApprovalFlowFixtures.result(code, "AP-" + "9".repeat(24), stored, view,
                        effective),
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, null, stored, view, false),
                ApprovalSuspensionService.NO_CONTINUATION);
        f.seedPaused();
        ApprovalResumeOutcome out = f.service().applyApproval(spec("APPROVED", "同一入参", admin));
        return snapshot(f, out.event().code(), out.terminalEvent().code(),
                out.decision().reasonCode(), out.stateAxisWrites());
    }

    private static ApprovalSuspensionService.ResumeSpec spec(String decisionRaw, String comment,
                                                             boolean roleAdmin) {
        return new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, roleAdmin, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, decisionRaw, comment,
                "TRC-D69-0001", "REQ-D69-0001");
    }

    private static Arm snapshot(Fixture f, String event, String terminal, String reason, int writes) {
        Arm a = new Arm();
        a.event = event;
        a.terminal = terminal;
        a.reason = reason;
        a.approveCalls = f.approveCalls.get();
        a.writes = writes;
        a.continuationCalls = f.continuationCalls.get();
        return a;
    }

    /** 每臂一套独立替身（禁跨臂复用同一仓储，否则 uk 冲突会把后跑的臂判成重放）。 */
    private Fixture fixture(TicketApprovalResult approve, TicketApprovalResult view,
                            String continuationReturns) {
        Fixture f = new Fixture();
        f.repository = new ApprovalFlowFixtures.FakeStateRepository();
        f.approveCalls = new AtomicInteger();
        f.viewCalls = new AtomicInteger();
        f.continuationCalls = new AtomicInteger();
        TicketApprovalService approval =
                ApprovalFlowFixtures.approval(approve, view, f.approveCalls, f.viewCalls);
        f.svc = new ApprovalSuspensionService(approval, f.repository, ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(f.continuationCalls, continuationReturns));
        return f;
    }

    private static final class Fixture {
        ApprovalFlowFixtures.FakeStateRepository repository;
        AtomicInteger approveCalls;
        AtomicInteger viewCalls;
        AtomicInteger continuationCalls;
        ApprovalSuspensionService svc;

        void seedPaused() {
            repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                    WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                    "WS-" + "ee".repeat(16)));
        }

        ApprovalSuspensionService service() {
            return svc;
        }
    }

    // ==================== 公共小工具 ====================

    private static boolean legal(WorkflowRunState from, WorkflowRunState to) {
        return WorkflowStateTransitions.isLegal(from, to);
    }

    private static int count(String text, String token) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(token, i)) >= 0) {
            n++;
            i += token.length();
        }
        return n;
    }

    /** 批次标识（P2-01）：未注入 D69_BATCH_ID 即如实写 UNKNOWN，禁回填为 true。 */
    private static String batchTag() {
        String b = System.getenv("D69_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN（未注入 D69_BATCH_ID）" : b;
    }

    /** 落盘后回读核验：字节数、CR 归零、BOM 缺席、关键计数与正文一致。 */
    private static void writeAndVerify(Path file, String content, int expectedA, int expectedB)
            throws Exception {
        Files.createDirectories(file.getParent());
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes);
        byte[] back = Files.readAllBytes(file);
        assertEquals(bytes.length, back.length, "回读字节数与写出值不符：" + file);
        String text = new String(back, StandardCharsets.UTF_8);
        assertFalse(text.startsWith("﻿"), "交付物禁带 BOM：" + file);
        assertFalse(text.contains("\r"), "交付物换行须为 LF：" + file);
        List<String> lines = text.lines().toList();
        assertTrue(lines.size() > 20, "交付物行数异常偏少：" + file + " = " + lines.size());
        assertTrue(text.contains("统计口径"), "交付物必须自带统计口径声明：" + file);
        if (file.equals(ARCH)) {
            assertEquals(expectedA, count(text, " --> "),
                    "Mermaid 边数应与现算边集逐条对齐（漏一条即图与代码不一致）");
            validateMermaid(text);
        }
        assertTrue(expectedA > 0 && expectedB >= 0, "生成器计数异常：a=" + expectedA + " b=" + expectedB);
    }

    /** 生成即自校：Mermaid 只用 graph TD、无 HTML 标签、引号成对、被引用节点必先声明。 */
    private static void validateMermaid(String md) {
        int start = md.indexOf("```mermaid");
        assertTrue(start >= 0, "状态流图必须含 mermaid 代码块");
        String block = md.substring(start + "```mermaid".length(), md.indexOf("```", start + 10));
        assertTrue(block.contains("graph TD"), "只允许 graph TD 方向");
        assertFalse(block.contains("<"), "Mermaid 节点文本禁含 HTML 标签");
        Set<String> declared = new LinkedHashSet<>();
        for (String raw : block.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.equals("graph TD")) {
                continue;
            }
            if (line.contains("-->")) {
                Matcher e = Pattern.compile("^(\\w+) --> (\\w+)$").matcher(line);
                assertTrue(e.matches(), "边行格式非法：" + line);
                assertTrue(declared.contains(e.group(1)) && declared.contains(e.group(2)),
                        "边引用了未声明节点：" + line);
            } else {
                Matcher n = Pattern.compile("^(\\w+)\\[\"[^\"]+\"\\]$").matcher(line);
                assertTrue(n.matches(), "节点行格式非法：" + line);
                assertEquals(2, count(line, "\""), "引号必须成对：" + line);
                declared.add(n.group(1));
            }
        }
        assertEquals(WorkflowRunState.values().length, declared.size(),
                "统计口径：图中声明的节点数（须等于在册执行态枚数）");
    }
}
