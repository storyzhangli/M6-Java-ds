package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowStage;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 失败源分类（D68「失败分支、重试与终止」的第一权威轴，封闭 4 值）。
 *
 * <p><b>为什么需要第四件枚举而不是直接读 {@link WorkflowFailureCode}</b>：需求把失败面切成
 * 「检索为空／工具失败／模型超时／业务冲突」四类，而 {@link WorkflowFailureCode} 的 18 枚是按
 * <b>对外权威来源</b>（工具面 8／RAG 面 4／审批面 4／主链面 2）分组的——同一来源里既混着
 * 可恢复的瞬态故障（{@code TOOL_UPSTREAM_ERROR}），也混着不可恢复的规则拒绝
 * （{@code TOOL_DENIED_ROLE}）。若把恢复语义直接挂在失败码上，就会出现「按码名猜是否可重试」
 * 的第二套口径（DEC-05 甲／DEC-06 甲）。因此本件只做<b>再分组</b>：
 * 一枚失败码恰属一个失败源，不增码、不改码、不改既有码的权威指向。</p>
 *
 * <p><b>分区闭合是本件的可证伪点</b>（由 {@code FailureSourceMappingTest} 现算断言）：
 * ① 四源的码集两两不相交；② 并集恰等于 {@link WorkflowFailureCode} 全 18 枚（无漏无余）；
 * ③ 每枚码的 {@code authorityType()} 与本类声明的来源族一致；④ 每源声明的阶段态
 * 必须全部是 {@link WorkflowStage#terminal()} 为 {@code true} 的枚——
 * 也就是说「被认成失败」的阶段集合与在册 18 阶段里的 14 枚终止态真子集互不矛盾。
 * 阶段轴允许跨源共享（{@code TIMEOUT} 同时是工具面超时与模型面超时的观测态），
 * 但码轴绝不允许跨源共享。</p>
 *
 * <p><b>seq 轴</b>：与本仓其余台账枚举同形制，序号 1..4 连续、无空洞、与
 * {@link #values()} 声明序一致（{@code RecoveryStructureTest} 断言）。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
public enum FailureSource {

    /**
     * 检索为空：零命中、命中不足以回答、数据源不可读三类。
     *
     * <p>处置基准＝<b>不重驱</b>。理由不是「预算不够」，而是「空结果是确定性判定而非瞬态故障」：
     * {@code WorkflowStage.NO_HIT}／{@code NO_USABLE_CONTEXT} 的 {@code terminal=true} 已在册，
     * 主链对此的既有出口是受控拒答（{@code MainlineOutcome.REFUSED_NO_EVIDENCE}）。
     * 把零命中改成重试，等于用重复外呼掩盖知识库缺内容。</p>
     */
    EVIDENCE_EMPTY(1, "检索为空",
            EnumSet.of(WorkflowFailureCode.NO_EVIDENCE,
                    WorkflowFailureCode.INSUFFICIENT_EVIDENCE,
                    WorkflowFailureCode.TOOL_DATA_UNAVAILABLE),
            EnumSet.of(WorkflowStage.NO_HIT, WorkflowStage.NO_USABLE_CONTEXT)),

    /**
     * 工具失败：工具面 8 枚码中除「数据源不可用」之外的 7 枚（含越权拒绝与入参门）。
     *
     * <p>越权类（{@code TOOL_DENIED_*}／{@code TOOL_SIDE_EFFECT_FORBIDDEN}）落在此源而**不**单独
     * 成类，是为了不在本代发明第五类语义；它们的「不可重驱」由节点契约的
     * {@code retryableOn} 为空集自然挡住（见 {@code RecoveryPolicy} 判定序第 1 闸），
     * 而不是靠给拒绝类另开一条支路。</p>
     */
    TOOL_FAILURE(2, "工具失败",
            EnumSet.of(WorkflowFailureCode.TOOL_UPSTREAM_ERROR,
                    WorkflowFailureCode.TOOL_TIMEOUT,
                    WorkflowFailureCode.TOOL_ARGS_INVALID,
                    WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN,
                    WorkflowFailureCode.TOOL_DENIED_CONTEXT,
                    WorkflowFailureCode.TOOL_DENIED_SCOPE,
                    WorkflowFailureCode.TOOL_DENIED_ROLE),
            EnumSet.of(WorkflowStage.TOOL_ERROR, WorkflowStage.ARGS_INVALID,
                    WorkflowStage.DENIED, WorkflowStage.UNSUPPORTED, WorkflowStage.TIMEOUT)),

    /**
     * 模型超时与产出不可用：主链面 2 枚（{@code MODEL_TIMEOUT}／{@code INTENT_CLASSIFY_FAILED}）
     * ＋RAG 面的生成后校验 1 枚。
     *
     * <p>三枚合源的定义性事实：它们的权威都指向「模型／生成产物的可用性」而非工具契约
     * （{@code MainlineReasonCode} 两枚是 DEC-05 乙 授权的最小第四源，
     * {@code GENERATION_VALIDATION_FAILED} 指向 {@code RagReasonCode}）。
     * 本代唯一允许对它做链级重驱的失败族——因为产出轴失败既可能是瞬态
     * （上游截止、限流），也可能是内容本身不合格，需要预算闸与节点契约共同判定。</p>
     */
    MODEL_TIMEOUT(3, "模型超时与产出不可用",
            EnumSet.of(WorkflowFailureCode.MODEL_TIMEOUT,
                    WorkflowFailureCode.INTENT_CLASSIFY_FAILED,
                    WorkflowFailureCode.GENERATION_VALIDATION_FAILED),
            EnumSet.of(WorkflowStage.GENERATION_FAILED, WorkflowStage.TIMEOUT)),

    /**
     * 业务冲突：证据互斥、幂等冲突、审批入参非法、草稿过期、审计写失败。
     *
     * <p>处置基准＝<b>转人工，绝不自动重驱</b>。{@code EVIDENCE_CONFLICT} 的在册纪律是
     * 「禁择一洗白」；{@code APPROVAL_IDEMPOTENCY_CONFLICT} 的在册纪律是「同键不同载荷＝409」；
     * 两者的共同点是<b>再跑一次并不会让冲突消失</b>。审计写失败（{@code APPROVAL_AUDIT_UNAVAILABLE}）
     * 归入本源，是因为它属于「治理面拒绝收口」而非「执行面瞬态故障」，
     * 按 fail-closed 必须停，而不是重投台账。</p>
     */
    BUSINESS_CONFLICT(4, "业务冲突",
            EnumSet.of(WorkflowFailureCode.EVIDENCE_CONFLICT,
                    WorkflowFailureCode.APPROVAL_ARGS_INVALID,
                    WorkflowFailureCode.APPROVAL_IDEMPOTENCY_CONFLICT,
                    WorkflowFailureCode.APPROVAL_TICKET_EXPIRED,
                    WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE),
            EnumSet.of(WorkflowStage.EVIDENCE_CONFLICT, WorkflowStage.REJECTED, WorkflowStage.EXPIRED));

    /** 码轴分区总数（＝{@link WorkflowFailureCode} 枚数，本件闭合判据的期望值）。 */
    public static final int CODE_PARTITION_TOTAL = WorkflowFailureCode.values().length;

    /** 失败源枚数（需求四项，禁增删）。 */
    public static final int WIDTH = 4;

    /** 失败码 → 失败源的唯一映射（装配期构建，只读）。 */
    private static final Map<WorkflowFailureCode, FailureSource> CODE_MAP = buildCodeMap();

    private final int seq;

    private final String description;

    private final Set<WorkflowFailureCode> codes;

    private final Set<WorkflowStage> stages;

    FailureSource(int seq, String description, Set<WorkflowFailureCode> codes, Set<WorkflowStage> stages) {
        this.seq = seq;
        this.description = description;
        this.codes = Collections.unmodifiableSet(EnumSet.copyOf(codes));
        this.stages = Collections.unmodifiableSet(EnumSet.copyOf(stages));
    }

    private static Map<WorkflowFailureCode, FailureSource> buildCodeMap() {
        Map<WorkflowFailureCode, FailureSource> m = new EnumMap<>(WorkflowFailureCode.class);
        for (FailureSource source : values()) {
            for (WorkflowFailureCode code : source.codes) {
                if (m.put(code, source) != null) {
                    throw new IllegalStateException("WF_SOURCE_CODE_OVERLAP: " + code
                            + " 被两枚失败源同时认领（码轴必须两两不相交）");
                }
            }
        }
        return Collections.unmodifiableMap(m);
    }

    /** 机器码即枚举名（全仓同形纪律）。 */
    public String code() {
        return name();
    }

    public int seq() {
        return seq;
    }

    public String description() {
        return description;
    }

    /** 本源认领的失败码（只读）。 */
    public Set<WorkflowFailureCode> codes() {
        return codes;
    }

    /** 本源可观测到的阶段态（只读；允许跨源共享，见类注释）。 */
    public Set<WorkflowStage> stages() {
        return stages;
    }

    /**
     * 唯一反查入口：失败码 → 失败源。
     *
     * @throws IllegalArgumentException 入参为 {@code null}（无失败码就没有失败源，
     *                                  「链没失败」由 {@code RecoveryPolicy} 的 NO_FAILURE 臂表达，
     *                                  禁在此返回 null 让上层各自兜底成第二口径）
     */
    public static FailureSource of(WorkflowFailureCode code) {
        if (code == null) {
            throw new IllegalArgumentException("WF_SOURCE_REJECT_NULL: 无失败码不构成失败源");
        }
        FailureSource source = CODE_MAP.get(code);
        if (source == null) {
            throw new IllegalArgumentException("WF_SOURCE_UNMAPPED: " + code
                    + " 不在四源并集内（新增失败码必须同时在此认领，否则恢复策略看不见它）");
        }
        return source;
    }

    /**
     * 自证（装配期与测试期共用，禁只在测试里跑）：码轴是 18 枚的无重叠全覆盖。
     *
     * <p>与 {@code WorkflowDefinition#assertClosed()} 同一条纪律：拓扑/映射类常量表必须在
     * 被消费前自证闭合，否则「漏认领一枚码」只会在真实故障发生时才暴露——
     * 而那时正是系统最需要恢复策略工作的时刻。</p>
     */
    public static void assertPartitioned() {
        Set<WorkflowFailureCode> union = new LinkedHashSet<>();
        int declared = 0;
        int terminalStages = 0;
        for (WorkflowStage stage : WorkflowStage.values()) {
            if (stage.terminal()) {
                terminalStages++;
            }
        }
        for (FailureSource source : values()) {
            declared += source.codes.size();
            union.addAll(source.codes);
            for (WorkflowFailureCode code : source.codes) {
                if (code == null) {
                    throw new IllegalStateException("WF_SOURCE_CODE_NULL: " + source);
                }
            }
            for (WorkflowStage stage : source.stages) {
                if (!stage.terminal()) {
                    throw new IllegalStateException("WF_SOURCE_STAGE_NOT_TERMINAL: " + source
                            + " 认领了非终止阶段 " + stage
                            + "（在册 18 阶段中终止态 " + terminalStages + " 枚）");
                }
            }
        }
        if (values().length != WIDTH) {
            throw new IllegalStateException("WF_SOURCE_WIDTH_DRIFT: 期望 " + WIDTH + "，实=" + values().length);
        }
        if (union.size() != CODE_PARTITION_TOTAL || declared != CODE_PARTITION_TOTAL) {
            throw new IllegalStateException("WF_SOURCE_PARTITION_INCOMPLETE: 并集=" + union.size()
                    + " 声明合计=" + declared + " 在册码=" + CODE_PARTITION_TOTAL
                    + "（漏认领或重复认领，两两不相交且全覆盖是硬判据）");
        }
        int index = 0;
        for (FailureSource source : values()) {
            index++;
            if (source.seq != index) {
                throw new IllegalStateException("WF_SOURCE_SEQ_GAP: " + source + " seq=" + source.seq
                        + " 声明序=" + index);
            }
        }
    }
}
