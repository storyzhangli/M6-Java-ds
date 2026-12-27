package com.zl.d74.workflow.regress;

import com.zl.d74.equipment.model.CandidateSourceType;
import com.zl.d74.equipment.model.CandidateStatus;
import com.zl.d74.equipment.model.EquipmentTicketCandidate;
import com.zl.d74.equipment.model.TicketCategory;
import com.zl.d74.tool.adapter.SessionDerivedTicketAdapter;
import com.zl.d74.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d74.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d74.tool.draft.TicketDraftStatus;
import com.zl.d74.workflow.failure.LoopGuard;
import com.zl.d74.workflow.mainline.MainlineRequest;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.regress.RecoverableNodeCatalog;
import com.zl.d74.workflow.resume.ResumeTaskPolicy;
import com.zl.d74.workflow.route.MybatisRouteDecisionRepository;
import com.zl.d74.workflow.route.RouteDecisionJournal;
import com.zl.d74.workflow.state.WorkflowStateEventPolicy;
import com.zl.d74.workflow.state.WorkflowRunState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 幂等键轴册（交付物②的唯一机读来源，本代唯一登记处）。
 *
 * <p><b>零复刻纪律</b>：八枚轴的<b>前缀与列宽一律现读在册公开常量</b>
 * （{@code WorkflowStateEventPolicy.EVENT_PREFIX}／{@code MainlineRequest} 的
 * {@code WFS-} 生成器／{@code TicketDraftIdempotencyPolicy.KEY_PREFIX}／
 * {@code TicketApprovalIdempotencyPolicy.APPROVAL_PREFIX}／{@code ResumeTaskPolicy.TASK_PREFIX}／
 * {@code LoopGuard.CHAIN_ID_PREFIX}／{@code MybatisRouteDecisionRepository.DECISION_ID_PREFIX}／
 * {@code SessionDerivedTicketAdapter.REF_PREFIX}）。在册件若改了前缀，本册自动跟随，
 * 且 {@code IdempotencyKeyRegressionTest} 的跨轴互斥闸与库面对账闸立刻判红——
 * 这比“手抄一份前缀表”值钱的地方就在于它会随真相一起变红或变绿。</p>
 *
 * <p><b>样本键不是编造的</b>：稳定轴的样本键由<b>在册构造函数本身</b>算出（同输入同值），
 * 随机轴（{@code WFS-}／{@code WFC-}／{@code RTD-}）只断言形态与互不重复，
 * 不宣称逐字稳定，故 {@link IdempotencyKeyAxis#stablySampled()} 为假并在报告里如实外显。</p>
 *
 * <p><b>库面兜底</b>：{@code dbUk} 写成 DDL 里的 {@code uk_*} 索引名，由测试在
 * {@code src/main/resources/db/*.sql} 现扫命中；对不上即说明“键改了、库没改”或反之，
 * 这正是本代要回归的那类漂移。</p>
 */
public final class IdempotencyKeyLedger {

    /** 轴数（与 {@link IdempotencyKeyAxis.KeyAxis#WIDTH} 现算对账）。 */
    public static final int WIDTH = IdempotencyKeyAxis.KeyAxis.WIDTH;

    /** 固定租户轴（样本键用；与在册闸一致，禁含分隔符）。 */
    public static final String FIXTURE_TENANT = "two-d74-regress";

    /** 固定用户轴。 */
    public static final String FIXTURE_ACTOR = "u-d74-regress";

    /** 固定审核者轴。 */
    public static final String FIXTURE_APPROVER = "u-d74-auditor";

    /** 固定设备标识（过 {@code DEVICE_PATTERN}）。 */
    public static final String FIXTURE_DEVICE = "D74-EQ-001";

    /** 固定故障码（过 {@code FAULT_CODE_PATTERN}）。 */
    public static final String FIXTURE_FAULT = "E01";

    /** 固定窗口桶（避免样本键随时间漂移）。 */
    public static final long FIXTURE_BUCKET = 0L;

    /** 在册序轴表。 */
    private static final List<IdempotencyKeyAxis> AXES = build();

    private IdempotencyKeyLedger() {
    }

    private static List<IdempotencyKeyAxis> build() {
        List<IdempotencyKeyAxis> out = new ArrayList<>(WIDTH);

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.STATE_EVENT,
                WorkflowStateEventPolicy.EVENT_PREFIX,
                WorkflowStateEventPolicy.EVENT_KEY_PATTERN.pattern(),
                IdempotencyKeyAxis.FormOrigin.IN_REGISTER,
                "WorkflowStateEventPolicy#keyOf",
                IdempotencyKeyAxis.Determinism.DETERMINISTIC,
                true,
                "uk_two_workflow_state_run",
                WorkflowStateEventPolicy.KEY_MAX_LENGTH,
                writeSideNodes(),
                "同租户同 run 同迁移同节点同步序＝同键，重放命中同一事件行；一个 run 只有一行当前位"
                        + "（uk_two_workflow_state_run），重复推进由 version CAS 判负。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.RUN,
                "WFS-",
                "^WFS-[0-9a-f]{32}$",
                IdempotencyKeyAxis.FormOrigin.DERIVED_FROM_CONSTANTS,
                "MainlineRequest#newRunId",
                IdempotencyKeyAxis.Determinism.NONCE_RANDOM,
                false,
                "uk_two_workflow_run_id",
                WorkflowStateEventPolicy.ID_MAX_LENGTH,
                allNodes(),
                "每次调用取新值（128-bit 随机），因此重入同一次对话不是同 run；形态权威在"
                        + "WorkflowStateEventPolicy.RUN_ID_PATTERN，入口不另写号段规则。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.TICKET_DRAFT,
                TicketDraftIdempotencyPolicy.KEY_PREFIX,
                WorkflowStateEventPolicy.DRAFT_ID_PATTERN.pattern(),
                IdempotencyKeyAxis.FormOrigin.IN_REGISTER,
                "TicketDraftIdempotencyPolicy#keyOf",
                IdempotencyKeyAxis.Determinism.DETERMINISTIC,
                true,
                "uk_two_ticket_draft_key",
                TicketDraftIdempotencyPolicy.KEY_MAX_LENGTH,
                Set.of(WorkflowNode.EMIT),
                "四轴（租户／用户／设备／故障码）＋窗口桶取摘要：同窗口内重复提单同键，"
                        + "draftId 与键同值，故 uk_two_ticket_draft_id 逻辑冗余但保留（可查性）。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.TICKET_APPROVAL,
                TicketApprovalIdempotencyPolicy.APPROVAL_PREFIX,
                "^" + TicketApprovalIdempotencyPolicy.APPROVAL_PREFIX + "[0-9a-f]{32}$",
                IdempotencyKeyAxis.FormOrigin.DERIVED_FROM_CONSTANTS,
                "TicketApprovalIdempotencyPolicy#keyOf",
                IdempotencyKeyAxis.Determinism.DETERMINISTIC,
                true,
                "uk_two_ticket_approval_key",
                TicketApprovalIdempotencyPolicy.KEY_MAX_LENGTH,
                Set.of(WorkflowNode.APPROVAL),
                "同键同载荷＝重放现值，同键异载荷＝APPROVAL_IDEMPOTENCY_CONFLICT；"
                        + "decision 轴只接受 APPROVED／REJECTED，终态不可由请求指定。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.RESUME_TASK,
                ResumeTaskPolicy.TASK_PREFIX,
                "^" + ResumeTaskPolicy.TASK_PREFIX + "[0-9a-f]{"
                        + WorkflowStateEventPolicy.KEY_BODY_LENGTH + "}$",
                IdempotencyKeyAxis.FormOrigin.DERIVED_FROM_CONSTANTS,
                "ResumeTaskPolicy#taskKeyOf",
                IdempotencyKeyAxis.Determinism.DETERMINISTIC,
                true,
                "uk_two_approval_resume_task_key",
                0,
                Set.of(WorkflowNode.APPROVAL),
                "三轴（租户／草稿／审批标识）确定性派生，禁时间戳与随机位；"
                        + "一次审批最多一条恢复任务，重复回写撞键即判重放而非二次续链。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.CHAIN_ATTEMPT,
                LoopGuard.CHAIN_ID_PREFIX,
                LoopGuard.CHAIN_ID_PATTERN.pattern(),
                IdempotencyKeyAxis.FormOrigin.IN_REGISTER,
                "LoopGuard#newChainId",
                IdempotencyKeyAxis.Determinism.NONCE_RANDOM,
                false,
                "uk_two_workflow_recovery_attempt",
                0,
                autoRetryNodes(),
                "链标识一次新建一个，尝试序号由 (chain_id, attempt_no) 唯一键与"
                        + "LoopGuard 上限共同约束，越限即 WF_LOOP_GUARD_TRIP（禁无限重驱）。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.ROUTE_DECISION,
                MybatisRouteDecisionRepository.DECISION_ID_PREFIX,
                "^" + MybatisRouteDecisionRepository.DECISION_ID_PREFIX + "[0-9a-f]{32}$",
                IdempotencyKeyAxis.FormOrigin.DERIVED_FROM_CONSTANTS,
                "RouteDecisionJournal#newDecisionId",
                IdempotencyKeyAxis.Determinism.NONCE_RANDOM,
                false,
                "uk_two_route_decision_id",
                0,
                Set.of(WorkflowNode.CLASSIFY, WorkflowNode.RISK_GATE),
                "判定入账逐条新号（非幂等键），重复事件判据落在 trace_id 唯一键上；"
                        + "同 trace 冲突走在册 handleSameTrace 处置，禁静默追加第二行。"));

        out.add(new IdempotencyKeyAxis(
                IdempotencyKeyAxis.KeyAxis.CANDIDATE_REF,
                SessionDerivedTicketAdapter.REF_PREFIX,
                "^" + SessionDerivedTicketAdapter.REF_PREFIX + "[0-9a-f]{"
                        + (SessionDerivedTicketAdapter.OWNER_TAG_LEN + SessionDerivedTicketAdapter.CONTENT_TAG_LEN)
                        + "}$",
                IdempotencyKeyAxis.FormOrigin.DERIVED_FROM_CONSTANTS,
                "SessionDerivedTicketAdapter#refOf",
                IdempotencyKeyAxis.Determinism.DETERMINISTIC,
                true,
                "",
                0,
                Set.of(WorkflowNode.CLASSIFY),
                "会话派生候选的引用位（归属标签＋内容摘要），同候选人同候选内容同引用；"
                        + "无库面落点（本代不写候选表），越归属即 AUTH_FORBIDDEN→TOOL_DENIED_SCOPE。"));

        return List.copyOf(out);
    }

    private static Set<WorkflowNode> allNodes() {
        Set<WorkflowNode> all = new LinkedHashSet<>();
        for (RecoverableNodeEntry e : RecoverableNodeCatalog.entries()) {
            all.add(e.node());
        }
        return Set.copyOf(all);
    }

    private static Set<WorkflowNode> writeSideNodes() {
        return new LinkedHashSet<>(RecoverableNodeCatalog.writeSideNodes());
    }

    private static Set<WorkflowNode> autoRetryNodes() {
        return new LinkedHashSet<>(RecoverableNodeCatalog.autoRetryNodes());
    }

    /** 全部轴行（在册序）。 */
    public static List<IdempotencyKeyAxis> axes() {
        return AXES;
    }

    /** 单点取用，缺轴即抛。 */
    public static IdempotencyKeyAxis of(IdempotencyKeyAxis.KeyAxis axis) {
        for (IdempotencyKeyAxis a : AXES) {
            if (a.axis() == axis) {
                return a;
            }
        }
        throw new IllegalStateException("RG_LEDGER_MISSING: " + axis);
    }

    /** 行数（与轴枚举枚数现算对账）。 */
    public static int size() {
        return AXES.size();
    }

    /** 在册序前缀列表（用于跨轴互斥与呈现序对账）。 */
    public static List<String> prefixesInOrder() {
        List<String> out = new ArrayList<>(AXES.size());
        for (IdempotencyKeyAxis a : AXES) {
            out.add(a.prefix());
        }
        return List.copyOf(out);
    }

    /**
     * 由<b>在册构造函数本身</b>算出的稳定样本键。
     *
     * <p>只登记 {@code stablySampled()==true} 的四枚轴（{@code WS-}／{@code DR-}／{@code AP-}／
     * {@code ART-}）与 {@code CAND-} 引用位；随机号段轴请走 {@link #randomSample(IdempotencyKeyAxis)}。
     * 输入全部是本类的固定夹具，故同一次进程启动与下一次启动得到的键必须逐字相同——
     * 这就是「重启后同输入同键」的可复现证据。</p>
     */
    public static Map<IdempotencyKeyAxis.KeyAxis, String> stableSamples() {
        Map<IdempotencyKeyAxis.KeyAxis, String> m = new LinkedHashMap<>();
        String draftKey = TicketDraftIdempotencyPolicy.keyOf(FIXTURE_TENANT, FIXTURE_ACTOR,
                FIXTURE_DEVICE, FIXTURE_FAULT, FIXTURE_BUCKET);
        String approvalKey = TicketApprovalIdempotencyPolicy.keyOf(FIXTURE_TENANT, FIXTURE_APPROVER,
                draftKey, TicketDraftStatus.APPROVED);
        m.put(IdempotencyKeyAxis.KeyAxis.STATE_EVENT, WorkflowStateEventPolicy.keyOf(
                FIXTURE_TENANT, fixtureRunId(), WorkflowRunState.RUNNING,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.APPROVAL.name(), 7));
        m.put(IdempotencyKeyAxis.KeyAxis.TICKET_DRAFT, draftKey);
        m.put(IdempotencyKeyAxis.KeyAxis.TICKET_APPROVAL, approvalKey);
        m.put(IdempotencyKeyAxis.KeyAxis.RESUME_TASK,
                ResumeTaskPolicy.taskKeyOf(FIXTURE_TENANT, draftKey, approvalKey));
        m.put(IdempotencyKeyAxis.KeyAxis.CANDIDATE_REF,
                SessionDerivedTicketAdapter.refOf(FIXTURE_ACTOR, fixtureCandidate()));
        return Map.copyOf(m);
    }

    /** 随机号段轴的样本（只用于形态与唯一性断言，禁写进逐字对账）。 */
    public static String randomSample(IdempotencyKeyAxis axis) {
        return switch (axis.axis()) {
            case RUN -> MainlineRequest.newRunId();
            case CHAIN_ATTEMPT -> LoopGuard.newChainId();
            case ROUTE_DECISION -> RouteDecisionJournal.newDecisionId();
            default -> throw new IllegalStateException("RG_LEDGER_NOT_RANDOM: " + axis.axis()
                    + " 声明为稳定轴，请走 stableSamples()");
        };
    }

    /** 夹具 run 轴（确定性，形制过 {@code RUN_ID_PATTERN}）。 */
    public static String fixtureRunId() {
        return "WFS-" + com.zl.d74.tool.audit.ToolCallLedger
                .sha256Hex(FIXTURE_TENANT + "#d74-fixture-run")
                .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
    }

    /** 夹具候选（过 {@code refOf} 的在册摘要路径）。 */
    public static EquipmentTicketCandidate fixtureCandidate() {
        return new EquipmentTicketCandidate("设备温控异常复现采样", TicketCategory.THERMAL_COOLING,
                "MODEL-D74", FIXTURE_FAULT, FIXTURE_DEVICE, List.of("温升超限"), List.of(), "回归夹具",
                CandidateStatus.CANDIDATE, CandidateSourceType.USER_DESCRIPTION, true);
    }

    /** 有库面兜底的轴（交付物②的「库面唯一键」列对账范围）。 */
    public static Set<String> dbUkNames() {
        Set<String> seen = new LinkedHashSet<>();
        for (IdempotencyKeyAxis a : AXES) {
            if (!a.dbUk().isEmpty()) {
                seen.add(a.dbUk());
            }
        }
        return Set.copyOf(seen);
    }

    /** 逐行机读码（测试与证据件共用）。 */
    public static List<String> machineCodes() {
        List<String> out = new ArrayList<>(AXES.size());
        for (IdempotencyKeyAxis a : AXES) {
            out.add(a.machineCode());
        }
        return List.copyOf(out);
    }

    /**
     * 内部一致性自证：行数＝轴枚举枚数、前缀互斥且互不为前缀、每行样本合本行形态。
     *
     * @return 现算计数（供交付物表头引用，禁手抄）
     */
    public static Map<String, Integer> assertConsistent() {
        if (AXES.size() != WIDTH || AXES.size() != IdempotencyKeyAxis.KeyAxis.values().length) {
            throw new IllegalStateException("RG_DEF_LEDGER_WIDTH: 行数=" + AXES.size()
                    + " 轴枚=" + IdempotencyKeyAxis.KeyAxis.values().length + " 声明=" + WIDTH);
        }
        Set<IdempotencyKeyAxis.KeyAxis> seenAxis = new LinkedHashSet<>();
        for (IdempotencyKeyAxis a : AXES) {
            if (!seenAxis.add(a.axis())) {
                throw new IllegalStateException("RG_DEF_LEDGER_DUP: 轴重复登记 " + a.axis());
            }
        }
        List<String> prefixes = prefixesInOrder();
        for (int i = 0; i < prefixes.size(); i++) {
            for (int j = i + 1; j < prefixes.size(); j++) {
                String x = prefixes.get(i);
                String y = prefixes.get(j);
                if (x.equals(y) || x.startsWith(y) || y.startsWith(x)) {
                    throw new IllegalStateException("RG_DEF_LEDGER_PREFIX_COLLISION: 前缀互斥失败 "
                            + x + " ↔ " + y);
                }
            }
        }
        Map<IdempotencyKeyAxis.KeyAxis, String> samples = stableSamples();
        for (IdempotencyKeyAxis a : AXES) {
            if (!a.stablySampled()) {
                if (samples.containsKey(a.axis())) {
                    throw new IllegalStateException("RG_DEF_LEDGER_SAMPLE_CONFLICT: " + a.axis()
                            + " 声明非稳定却出现在稳定样本集");
                }
                if (!a.matches(randomSample(a))) {
                    throw new IllegalStateException("RG_DEF_LEDGER_RANDOM_FORM: " + a.axis() + " 随机样本不合形态");
                }
                continue;
            }
            String sample = samples.get(a.axis());
            if (sample == null) {
                throw new IllegalStateException("RG_DEF_LEDGER_SAMPLE_MISSING: " + a.axis());
            }
            if (!a.matches(sample)) {
                throw new IllegalStateException("RG_DEF_LEDGER_FORM: " + a.axis() + " 样本 " + sample
                        + " 不合在册形态 " + a.formPattern());
            }
            if (sample.length() > a.columnLimit() && a.columnLimit() > 0) {
                throw new IllegalStateException("RG_DEF_LEDGER_COLUMN: " + a.axis() + " 样本超列宽 "
                        + a.columnLimit());
            }
            for (IdempotencyKeyAxis other : AXES) {
                if (other.axis() != a.axis() && other.matches(sample)) {
                    throw new IllegalStateException("RG_DEF_LEDGER_FORM_AMBIGUOUS: 样本 " + sample
                            + " 同时合 " + a.axis() + " 与 " + other.axis() + " 的形态（跨轴可分辨性丢失）");
                }
            }
        }
        int deterministic = 0;
        int guarded = 0;
        int random = 0;
        for (IdempotencyKeyAxis a : AXES) {
            if (a.determinism() == IdempotencyKeyAxis.Determinism.DETERMINISTIC) {
                deterministic++;
            }
            if (a.determinism() == IdempotencyKeyAxis.Determinism.NONCE_RANDOM) {
                random++;
            }
            if (!a.dbUk().isEmpty()) {
                guarded++;
            }
        }
        return Map.of("axes", AXES.size(), "rows", AXES.size(), "deterministic", deterministic,
                "dbGuarded", guarded, "random", random);
    }

    /** 交付物表格行（Markdown；样本值现算，随机轴只出形态）。 */
    public static List<String> markdownRows() {
        Map<IdempotencyKeyAxis.KeyAxis, String> samples = stableSamples();
        List<String> out = new ArrayList<>(AXES.size());
        for (IdempotencyKeyAxis a : AXES) {
            String shown = a.stablySampled() ? samples.get(a.axis()) : "（随机号段，逐字不stable）";
            out.add("| `" + a.prefix() + "` | " + a.axis().title() + " | `" + a.constructor() + "` | "
                    + a.determinism().name() + " | " + shown + " | `"
                    + (a.dbUk().isEmpty() ? "无库面落点" : a.dbUk()) + "` | "
                    + a.nodes().size() + " 枚节点 |");
        }
        return List.copyOf(out);
    }
}
