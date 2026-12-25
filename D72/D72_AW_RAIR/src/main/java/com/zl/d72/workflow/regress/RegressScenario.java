package com.zl.d72.workflow.regress;

import com.zl.d72.workflow.model.WorkflowNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 一条回归用例（交付物①「恢复测试」的用例行，本代唯一清单）。
 *
 * <p>用例只声明<b>测什么、在哪测、期望哪枚在册结论</b>，不含执行逻辑；执行由
 * {@link RegressReplayRunner} 现调在册件完成。这样切的原因是交付物必须能回答
 * 「这条用例凭什么算绿」：期望值写成在册机读码（{@link #expected()}），实值由 Runner 现算，
 * 两者不一致即 {@link RegressVerdict#DRIFT}，不接受口头声明通过。</p>
 *
 * @param caseId   用例号，格式 {@code D72-Rnn}
 * @param fault    所属故障轴
 * @param title    中文题名
 * @param nodes    触达节点（禁空集；全链用 {@link #ANY_NODE}）
 * @param axis     触达键轴前缀（不涉键用 {@link #NO_AXIS_CASE}）
 * @param entry    执行位点 {@code ClassName#method}
 * @param expected 期望在册结论（机读码或枚名，禁业务文案）
 * @param note     判据说明（进交付物）
 */
public record RegressScenario(String caseId,
                              RegressFaultKind fault,
                              String title,
                              Set<WorkflowNode> nodes,
                              String axis,
                              String entry,
                              String expected,
                              String note) {

    /** 全链标记（触达所有节点时用，避免逐枚罗列造成序漂移）。 */
    public static final Set<WorkflowNode> ANY_NODE = Set.copyOf(List.of(WorkflowNode.values()));

    /** 不涉具体键轴的标记（链路级用例）。 */
    public static final String NO_AXIS_CASE = "-";

    /** 用例总数（结构测试现算对账）。 */
    public static final int CASE_COUNT = 24;

    /** 本包断言前缀（本代自造、只在本包出现的机读码，结构测试须核对不得进响应体）。 */
    public static final String OWN_CODE_PREFIX = "RG_";

    private static final List<RegressScenario> CASES = build();

    public RegressScenario {
        Objects.requireNonNull(fault, "fault 不可为 null");
        nodes = Set.copyOf(Objects.requireNonNull(nodes, "nodes 不可为 null"));
        if (caseId == null || !caseId.matches("^D72-R\\d{2}$")) {
            throw new IllegalArgumentException("RG_CASE_REJECT_ID: 用例号须为 D72-Rnn，实=" + caseId);
        }
        if (title == null || title.isBlank() || expected == null || expected.isBlank()
                || note == null || note.isBlank()) {
            throw new IllegalArgumentException("RG_CASE_REJECT_BLANK: 题名／期望／判据不可为空，用例=" + caseId);
        }
        if (!entry.contains("#")) {
            throw new IllegalArgumentException("RG_CASE_REJECT_ENTRY_FORM: 执行位点须 ClassName#method，实="
                    + entry);
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("RG_CASE_REJECT_NODE_EMPTY: 用例 " + caseId + " 未声明触达节点");
        }
        if (axis == null || axis.isBlank()) {
            throw new IllegalArgumentException("RG_CASE_REJECT_AXIS: 用例 " + caseId + " 的轴标记不可为空");
        }
    }

    /** 全部用例（在册序）。 */
    public static List<RegressScenario> all() {
        return CASES;
    }

    /** 按故障轴取用（在册序）。 */
    public static List<RegressScenario> byFault(RegressFaultKind fault) {
        List<RegressScenario> out = new ArrayList<>();
        for (RegressScenario c : CASES) {
            if (c.fault() == Objects.requireNonNull(fault, "fault 不可为 null")) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }

    /** 单点取用，缺号即抛。 */
    public static RegressScenario of(String caseId) {
        for (RegressScenario c : CASES) {
            if (c.caseId().equals(caseId)) {
                return c;
            }
        }
        throw new IllegalStateException("RG_CASE_MISSING: " + caseId);
    }

    /** 用例号列表（在册序，结构测试对账唯一性）。 */
    public static List<String> caseIds() {
        List<String> out = new ArrayList<>(CASES.size());
        for (RegressScenario c : CASES) {
            out.add(c.caseId());
        }
        return List.copyOf(out);
    }

    /** 清单自证：总数、号段唯一、每轴至少两例、期望结论为机读码非文案。 */
    public static Counts assertConsistent() {
        if (CASES.size() != CASE_COUNT) {
            throw new IllegalStateException("RG_DEF_CASE_COUNT: 用例数应=" + CASE_COUNT + "，实=" + CASES.size());
        }
        Set<String> ids = new LinkedHashSet<>();
        Map<RegressFaultKind, Integer> perKind = new EnumMap<>(RegressFaultKind.class);
        for (RegressScenario c : CASES) {
            if (!ids.add(c.caseId())) {
                throw new IllegalStateException("RG_DEF_CASE_DUP_ID: 用例号重复 " + c.caseId());
            }
            perKind.merge(c.fault(), 1, Integer::sum);
            if (c.expected().contains(" ") || c.expected().length() > 64) {
                throw new IllegalStateException("RG_DEF_CASE_EXPECTED_FORM: 期望结论须为机读码，用例=" + c.caseId());
            }
        }
        for (RegressFaultKind k : RegressFaultKind.values()) {
            if (perKind.getOrDefault(k, 0) < 2) {
                throw new IllegalStateException("RG_DEF_CASE_KIND_THIN: 故障轴 " + k + " 用例不足两枚");
            }
        }
        return new Counts(CASES.size(), Map.copyOf(perKind));
    }

    /** 用例清单的现算计数（进交付物表头，禁手抄）。 */
    public record Counts(int total, Map<RegressFaultKind, Integer> perKind) {
        public Counts {
            perKind = Map.copyOf(Objects.requireNonNull(perKind, "perKind 不可为 null"));
        }

        /** 指定轴的用例数。 */
        public int of(RegressFaultKind kind) {
            return perKind.getOrDefault(kind, 0);
        }
    }

    /** Markdown 行（交付物①表格；实值由调用方现算传入）。 */
    public String markdownRow(String verdictCode, String observed) {
        return "| " + caseId + " | " + fault.code() + " | " + title + " | `" + entry + "` | `" + expected
                + "` | " + verdictCode + " | " + (observed == null || observed.isBlank() ? "—" : observed) + " |";
    }

    /** 触达节点短名串（按位序，禁 Set 迭代序）。 */
    public String nodeCodes() {
        return nodes.stream().sorted(Comparator.comparingInt(WorkflowNode::position))
                .map(n -> "N" + n.position()).collect(Collectors.joining(","));
    }

    private static List<RegressScenario> build() {
        List<RegressScenario> c = new ArrayList<>(CASE_COUNT);
        Set<WorkflowNode> allNodes = ANY_NODE;
        Set<WorkflowNode> onlyRetrieve = Set.of(WorkflowNode.RETRIEVE);
        Set<WorkflowNode> onlyEmit = Set.of(WorkflowNode.EMIT);
        Set<WorkflowNode> onlyApproval = Set.of(WorkflowNode.APPROVAL);

        // ==== 轴一：进程重启（6 例）====
        c.add(new RegressScenario("D72-R01", RegressFaultKind.PROCESS_RESTART,
                "目录重建等价（二次装配＝新进程语义）", allNodes, NO_AXIS_CASE,
                "RecoverableNodeCatalog#machineCodes", OWN_CODE_PREFIX + "CATALOG_EQ",
                "两次独立装配的目录机读码必须逐行全等，否则恢复面依赖内存可变态"));
        c.add(new RegressScenario("D72-R02", RegressFaultKind.PROCESS_RESTART,
                "恢复判定与实例无关（判定件双实例同判）", onlyRetrieve, NO_AXIS_CASE,
                "RecoveryPolicy#decide", "RETRY_REDRIVE",
                "两个独立装配的 RecoveryPolicy 对同一事实快照必须给出同一处置"));
        c.add(new RegressScenario("D72-R03", RegressFaultKind.PROCESS_RESTART,
                "链尝试账册跨实例读同形", Set.of(WorkflowNode.RETRIEVE, WorkflowNode.AUDIT), "WFC-",
                "ChainAttemptLedger.InMemory#findByChainId", OWN_CODE_PREFIX + "LEDGER_EQ",
                "同一账册被第二个读取方取回时必须同序同行，禁进程私有缓存"));
        c.add(new RegressScenario("D72-R04", RegressFaultKind.PROCESS_RESTART,
                "退避排程只依赖时钟入参（禁组件自取时间）", onlyApproval, "ART-",
                "ResumeTaskPolicy#nextAttemptAt", OWN_CODE_PREFIX + "BACKOFF_EQ",
                "同一 now 与同一尝试号必须算出同一时刻，否则重启后重排不可复现"));
        c.add(new RegressScenario("D72-R05", RegressFaultKind.PROCESS_RESTART,
                "恢复入口是显式调用而非静默调度", Set.of(WorkflowNode.APPROVAL, WorkflowNode.EMIT), NO_AXIS_CASE,
                "ResumeDispatcher#dispatchDue", OWN_CODE_PREFIX + "NO_SCHEDULER",
                "本仓 @Scheduled 相关键实测为 false，恢复必须由显式入口触发（静默调度＝假绿）"));
        c.add(new RegressScenario("D72-R06", RegressFaultKind.PROCESS_RESTART,
                "无失败不空转（恢复判定不吞状态）", allNodes, NO_AXIS_CASE,
                "RecoveryContext#noFailure", "NO_FAILURE",
                "无失败码时只允许 NO_FAILURE 理由，禁把空转写成重驱"));

        // ==== 轴二：重复事件（6 例）====
        c.add(new RegressScenario("D72-R07", RegressFaultKind.DUPLICATE_EVENT,
                "事件键同轴重放同值（幂等锚点）", onlyEmit, "WS-",
                "WorkflowStateEventPolicy#keyOf", OWN_CODE_PREFIX + "KEY_DETERMINISTIC",
                "六轴入参全等必须产出同一 WS- 键"));
        c.add(new RegressScenario("D72-R08", RegressFaultKind.DUPLICATE_EVENT,
                "步序入键使同边不同步可分辨", onlyEmit, "WS-",
                "WorkflowStateEventPolicy#keyOf", OWN_CODE_PREFIX + "KEY_DISTINCT",
                "仅 stepSeq 不同必须产出不同键，否则两次推进会被误判为重放"));
        c.add(new RegressScenario("D72-R09", RegressFaultKind.DUPLICATE_EVENT,
                "草稿键同窗口重放同值", onlyEmit, "DR-",
                "TicketDraftIdempotencyPolicy#keyOf", OWN_CODE_PREFIX + "KEY_DETERMINISTIC",
                "同租户同用户同设备同故障码同窗口桶必须同键"));
        c.add(new RegressScenario("D72-R10", RegressFaultKind.DUPLICATE_EVENT,
                "重复尝试同结论幂等入账", onlyRetrieve, "WFC-",
                "ChainAttemptLedger.InMemory#append", OWN_CODE_PREFIX + "APPEND_ZERO",
                "同尝试号同结论必须返 0（不落第二行），异结论必须抛 REROLL"));
        c.add(new RegressScenario("D72-R11", RegressFaultKind.DUPLICATE_EVENT,
                "跳号入账被拒（禁伪造进度）", onlyRetrieve, "WFC-",
                "ChainAttemptLedger.InMemory#append", "WF_ATTEMPT_REJECT_GAP",
                "尝试号必须连续，跳号即拒"));
        c.add(new RegressScenario("D72-R12", RegressFaultKind.DUPLICATE_EVENT,
                "库面 run 轴唯一是最终兜底", Set.of(WorkflowNode.CONTEXT_LOAD, WorkflowNode.AUDIT), "WFS-",
                "IdempotencyKeyLedger#dbUkNames", "uk_two_workflow_state_run",
                "重复触发的兜底必须在库面唯一键上，且登记的键名须与 DDL 现扫对得上"));

        // ==== 轴三：数据库超时（5 例）====
        c.add(new RegressScenario("D72-R13", RegressFaultKind.DATABASE_TIMEOUT,
                "库访问异常归为可重试（瞬时故障）", onlyApproval, "ART-",
                "ResumeTaskPolicy#kindOf", "RUNTIME_FAILURE",
                "DataAccessException 族必须归瞬时，不得判成业务拒绝"));
        c.add(new RegressScenario("D72-R14", RegressFaultKind.DATABASE_TIMEOUT,
                "瞬时族处置为 RETRY 且阶梯严格递增", onlyApproval, "ART-",
                "ResumeTaskPolicy#dispositionOf", "RETRY",
                "分类到处置只有一张映射表，退避阶梯必须严格递增"));
        c.add(new RegressScenario("D72-R15", RegressFaultKind.DATABASE_TIMEOUT,
                "达上限即终止（禁无限循环）", onlyApproval, "ART-",
                "ResumeTaskPolicy#exhausted", "TERMINATE",
                "尝试号达上限后必须转人工收口；本代用有界循环实跑取证"));
        c.add(new RegressScenario("D72-R16", RegressFaultKind.DATABASE_TIMEOUT,
                "链级重驱超上限被硬拦", onlyRetrieve, "WFC-",
                "LoopGuard#assertWithinCap", "WF_LOOP_GUARD_TRIP",
                "越上限继续尝试必须抛在册机读码，而不是静默多跑一轮"));
        c.add(new RegressScenario("D72-R17", RegressFaultKind.DATABASE_TIMEOUT,
                "瞬态码表外一律不重驱（fail-closed）", Set.of(WorkflowNode.RETRIEVE, WorkflowNode.EMIT), "WFC-",
                "RecoveryPolicy#kindOf", OWN_CODE_PREFIX + "UNMAPPED_NO_REDRIVE",
                "只有三枚码具备瞬态语义，表外码不得获得重驱"));

        // ==== 轴四：审批回写（4 例）====
        c.add(new RegressScenario("D72-R18", RegressFaultKind.APPROVAL_WRITEBACK,
                "恢复任务键三轴确定性", onlyApproval, "ART-",
                "ResumeTaskPolicy#taskKeyOf", OWN_CODE_PREFIX + "KEY_DETERMINISTIC",
                "同租户同草稿同审批必须同键；轴含分隔符即歧义键须拒"));
        c.add(new RegressScenario("D72-R19", RegressFaultKind.APPROVAL_WRITEBACK,
                "终态无出边（回写重放不再推进）", onlyApproval, "ART-",
                "ResumeTaskStatus#legalSuccessors", OWN_CODE_PREFIX + "TERMINAL_NO_EDGE",
                "SUCCEEDED／TERMINAL 必须无后继，否则重复回写会再推进一次"));
        c.add(new RegressScenario("D72-R20", RegressFaultKind.APPROVAL_WRITEBACK,
                "非法迁移被闸拒（与 CAS 判负同轴）", onlyApproval, "ART-",
                "ResumeTaskStatus#isLegal", OWN_CODE_PREFIX + "ILLEGAL_REJECTED",
                "跳态与逆向迁移必须判非法，禁静默接受"));
        c.add(new RegressScenario("D72-R21", RegressFaultKind.APPROVAL_WRITEBACK,
                "唯一键冲突归状态冲突（不重试）", onlyApproval, "ART-",
                "ResumeTaskPolicy#kindOf", "STATE_CONFLICT",
                "DuplicateKeyException 即「已有人回写过」，重试等于绕过状态机"));

        // ==== 轴五：工具重复响应（3 例）====
        c.add(new RegressScenario("D72-R22", RegressFaultKind.TOOL_DUPLICATE_RESPONSE,
                "审批键同键同载荷重放同值", onlyApproval, "AP-",
                "TicketApprovalIdempotencyPolicy#keyOf", OWN_CODE_PREFIX + "KEY_DETERMINISTIC",
                "同四轴必须同键；approvalId 与键同值故一一映射"));
        c.add(new RegressScenario("D72-R23", RegressFaultKind.TOOL_DUPLICATE_RESPONSE,
                "审批键异裁决异值（冲突面可分辨）", onlyApproval, "AP-",
                "TicketApprovalIdempotencyPolicy#keyOf", OWN_CODE_PREFIX + "KEY_DISTINCT",
                "APPROVED 与 REJECTED 不得落同一键，否则拒绝会被批准的重放吞掉"));
        c.add(new RegressScenario("D72-R24", RegressFaultKind.TOOL_DUPLICATE_RESPONSE,
                "DUPLICATE 是审批节点唯一可自动重试种类", onlyApproval, "AP-",
                "WorkflowContracts#of", OWN_CODE_PREFIX + "RETRYABLE_ON_CLOSED",
                "APPROVAL 节点 retryableOn 必须恰为 {DUPLICATE}，且其余节点不得含它"));

        return List.copyOf(c);
    }

    @Override
    public String toString() {
        return Objects.requireNonNull(caseId, "caseId 不可为 null");
    }
}
