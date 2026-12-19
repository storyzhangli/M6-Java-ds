package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 主链阶段轴（第四轴，{@code WIDTH=5}；任务书 §2.1，DEC-02 甲）。
 *
 * <p><b>与在册三轴的关系是"折叠"，不是"替代"</b>：
 * {@link WorkflowNode}（8 值，拓扑轴）／{@code WorkflowStage}（18 值，对外结论轴）／
 * {@code WorkflowVerdict}（6 值，裁决轴）三枚全部零改（DEC-05 乙 只扩了
 * {@code WorkflowFailureCode}，未碰本轴）。本轴把 8 个治理节点折叠成主题四步＋治理尾段，
 * 使「输入校验→意图分类→证据检索→答案生成」这四步成为可直接断言的链路段落——
 * 本代主题（确定性主流程）的验收语句必须落在阶段粒度，而不是节点粒度。</p>
 *
 * <pre>
 * MainlinePhase (5)              ← WorkflowNode (8)
 *   INPUT_VALIDATE               ← AUTHZ
 *   INTENT_CLASSIFY              ← CLASSIFY
 *   EVIDENCE_RETRIEVAL           ← CONTEXT_LOAD, RETRIEVE
 *   ANSWER_GENERATION            ← RISK_GATE, EMIT
 *   GOVERNANCE                   ← APPROVAL, AUDIT
 * </pre>
 *
 * <p><b>两枚切法是本代设计决定，不是既成事实的转述</b>（DEC-02 甲）：
 * {@code CONTEXT_LOAD} 归 {@link #EVIDENCE_RETRIEVAL}——装载是检索的前置（模板渲染出的
 * 系统提示词决定检索词的上下文），不是独立主题；{@code RISK_GATE} 归
 * {@link #ANSWER_GENERATION}——风险闸在语义上是"产出前的受控闸"，与产出同段落，
 * 单独成段会让闸失效时无法区分"闸拒"与"生成拒"。</p>
 *
 * <p><b>治理节点必须独立成段</b>：若把 {@code APPROVAL}/{@code AUDIT} 并入
 * {@link #ANSWER_GENERATION}，则"生成失败"与"审计不可用"（fail-closed 面）会落在同一阶段
 * 而不可分，交付物③的阶段折叠序也会失去 4＋1 的判据（ML-2）。</p>
 *
 * <p><b>映射全射且互斥</b>：8 枚节点恰各归一枚阶段，缺任一节点即抛
 * {@code ML_DEF_PHASE_MAPPING_*}（构造期失败，不留到运行期）。单调性判据见
 * {@link #isMonotonic(List)}——主链上阶段序列只增不减，回退即链坏。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public enum MainlinePhase {

    /** 输入校验段：可信身份闸＋场景白名单闸（节点＝{@code AUTHZ}）。 */
    INPUT_VALIDATE("输入校验", 1),

    /** 意图分类段：事实抽取＋澄清判定＋工单候选（节点＝{@code CLASSIFY}）。 */
    INTENT_CLASSIFY("意图分类", 2),

    /** 证据检索段：上下文装载＋召回＋充分性评估门禁（节点＝{@code CONTEXT_LOAD}、{@code RETRIEVE}）。 */
    EVIDENCE_RETRIEVAL("证据检索", 3),

    /** 答案生成段：风险闸＋回答或工单草稿（节点＝{@code RISK_GATE}、{@code EMIT}）。 */
    ANSWER_GENERATION("答案生成", 4),

    /** 治理尾段：人工审批回显＋审计落账（节点＝{@code APPROVAL}、{@code AUDIT}）。 */
    GOVERNANCE("治理尾段", 5);

    /** 阶段轴宽度，测试锚点（ML-1：本值必须等于 {@code values().length}）。 */
    public static final int WIDTH = 5;

    /** 折叠映射单源（构造期闭合，禁在别处再建一张节点→阶段表）。 */
    private static final Map<WorkflowNode, MainlinePhase> FOLD = buildFold();

    /** 反向映射单源：阶段→节点，序按 {@link WorkflowNode#position()} 升序。 */
    private static final Map<MainlinePhase, List<WorkflowNode>> UNFOLD = buildUnfold();

    private final String description;
    private final int order;

    MainlinePhase(String description, int order) {
        this.description = description;
        this.order = order;
    }

    /** 机器码＝枚举名（与 D64/D65 三轴同一纪律，不产生第二套码）。 */
    public String code() {
        return name();
    }

    public String description() {
        return description;
    }

    /** 段序，从 1 起连续；单调性判定用本值，不用 {@code ordinal()}（声明序可被无意调换）。 */
    public int order() {
        return order;
    }

    /** 节点→阶段；缺登记即抛，禁返回 {@code null} 让调用方兜默认段。 */
    public static MainlinePhase of(WorkflowNode node) {
        MainlinePhase phase = FOLD.get(node);
        if (phase == null) {
            throw new IllegalArgumentException("ML_DEF_PHASE_MAPPING_NODE_UNREGISTERED: " + node);
        }
        return phase;
    }

    /** 阶段→节点清单（{@link WorkflowNode#position()} 升序，只读）。 */
    public static List<WorkflowNode> nodes(MainlinePhase phase) {
        return UNFOLD.get(phase);
    }

    /** 折叠映射表只读视图（供证据件现算，禁外部改写）。 */
    public static Map<WorkflowNode, MainlinePhase> foldTable() {
        return FOLD;
    }

    /**
     * 自证构造期闭合：8 枚节点全部有归属、5 枚阶段全部有节点、段序 1..5 无空洞。
     *
     * <p>本方法在静态初始化末尾调用——不闭合即类初始化失败（{@code ExceptionInInitializerError}），
     * 比任何运行期断言都早。</p>
     */
    public static String assertTotalMapping() {
        if (FOLD.size() != WorkflowNode.values().length) {
            throw new IllegalStateException("ML_DEF_PHASE_MAPPING_INCOMPLETE: 映射 "
                    + FOLD.size() + " 条，节点 " + WorkflowNode.values().length + " 枚");
        }
        if (WIDTH != values().length) {
            throw new IllegalStateException("ML_DEF_PHASE_MAPPING_WIDTH: WIDTH=" + WIDTH
                    + "，实枚=" + values().length);
        }
        for (MainlinePhase p : values()) {
            List<WorkflowNode> nodes = UNFOLD.get(p);
            if (nodes == null || nodes.isEmpty()) {
                throw new IllegalStateException("ML_DEF_PHASE_MAPPING_EMPTY: " + p);
            }
            int seen = 0;
            for (WorkflowNode n : nodes) {
                if (of(n) != p) {
                    throw new IllegalStateException("ML_DEF_PHASE_MAPPING_NOT_MUTEX: " + n);
                }
                seen++;
            }
            if (seen != nodes.size()) {
                throw new IllegalStateException("ML_DEF_PHASE_MAPPING_COUNT: " + p);
            }
        }
        for (int i = 1; i <= WIDTH; i++) {
            boolean hit = false;
            for (MainlinePhase p : values()) {
                hit |= p.order == i;
            }
            if (!hit) {
                throw new IllegalStateException("ML_DEF_PHASE_MAPPING_HOLE: 段序空洞 " + i);
            }
        }
        return "OK";
    }

    /**
     * 阶段单调性：序列非递减（同段多步合法，回退非法）。
     *
     * <p>主链一次 run 的期望阶段序为
     * {@code INPUT_VALIDATE → INTENT_CLASSIFY → EVIDENCE_RETRIEVAL → ANSWER_GENERATION → GOVERNANCE}
     * （正向链恰 5 段、6 步；负向臂提前收口则段数减少但绝不回退，ML-1/ML-2 双判据）。</p>
     */
    public static boolean isMonotonic(List<MainlinePhase> phases) {
        int previous = 0;
        for (MainlinePhase p : phases) {
            if (p == null) {
                return false;
            }
            if (p.order < previous) {
                return false;
            }
            previous = p.order;
        }
        return true;
    }

    private static Map<WorkflowNode, MainlinePhase> buildFold() {
        Map<WorkflowNode, MainlinePhase> m = new EnumMap<>(WorkflowNode.class);
        m.put(WorkflowNode.AUTHZ, INPUT_VALIDATE);
        m.put(WorkflowNode.CLASSIFY, INTENT_CLASSIFY);
        m.put(WorkflowNode.CONTEXT_LOAD, EVIDENCE_RETRIEVAL);
        m.put(WorkflowNode.RETRIEVE, EVIDENCE_RETRIEVAL);
        m.put(WorkflowNode.RISK_GATE, ANSWER_GENERATION);
        m.put(WorkflowNode.EMIT, ANSWER_GENERATION);
        m.put(WorkflowNode.APPROVAL, GOVERNANCE);
        m.put(WorkflowNode.AUDIT, GOVERNANCE);
        return Collections.unmodifiableMap(m);
    }

    private static Map<MainlinePhase, List<WorkflowNode>> buildUnfold() {
        Map<MainlinePhase, List<WorkflowNode>> m = new EnumMap<>(MainlinePhase.class);
        for (MainlinePhase p : values()) {
            m.put(p, new ArrayList<>());
        }
        for (WorkflowNode n : WorkflowNode.values()) {
            MainlinePhase p = FOLD.get(n);
            if (p != null) {
                m.get(p).add(n);
            }
        }
        Map<MainlinePhase, List<WorkflowNode>> frozen = new EnumMap<>(MainlinePhase.class);
        for (Map.Entry<MainlinePhase, List<WorkflowNode>> e : m.entrySet()) {
            frozen.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        return Collections.unmodifiableMap(frozen);
    }

    static {
        assertTotalMapping();
    }
}
