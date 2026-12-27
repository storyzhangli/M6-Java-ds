package com.zl.d74.workflow.acceptance;

import com.zl.d74.workflow.mainline.MainlinePhase;
import com.zl.d74.workflow.model.WorkflowNode;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 演示链阶段身份（D74「Workflow 阶段验收」净新增，封闭枚举 6 值）。
 *
 * <p><b>定位（与三轴的关系是"投影"，不是"第四轴"）</b>：本件回答「演示六步各落在链路的
 * 哪个位置、由哪件权威真件承载」。它复用而不替代既有轴——
 * {@link WorkflowNode}（8 值，拓扑轴）／{@link MainlinePhase}（5 段，阶段轴）
 * 全部零改；每个演示阶段经 {@link #phases()}／{@link #nodes()} 指回这两轴的子集，
 * 经 {@link #authority()} 指回唯一承载真件。与 {@code WorkflowStage} 的
 * 「受控别名、不新建语义」同纪律：演示阶段一旦自造状态词，验收结论就无法与
 * 台账／状态轴对账（项目 Prompt §6.1 文档-代码一致性）。</p>
 *
 * <p><b>为什么是 6 值而不是 8 值</b>：任务书主项目增量的演示粒度是
 * 「问设备故障→检索证据→查询设备/工单→创建草稿→人工审批→完成/驳回」。
 * {@code AUTHZ+CLASSIFY} 合并为 {@link #FAULT_QUERY}（用户视角"问了一次故障"，
 * 鉴权与分类是其内部实现，拆开会让六步演示变成八步，与任务书字面不符）；
 * {@code CONTEXT_LOAD+RETRIEVE} 合并为 {@link #EVIDENCE_RETRIEVAL}；
 * {@code RISK_GATE+EMIT} 拆开——{@link #DEVICE_TICKET_LOOKUP} 与
 * {@link #DRAFT_CREATE} 分别是"读工具面"与"写草稿面"，两面的失败语义
 * （{@code TOOL_UPSTREAM_ERROR} vs {@code TOOL_SIDE_EFFECT_FORBIDDEN}）
 * 必须可分，合段即无法登记（决策表见 {@code WorkflowStageAcceptanceService.SCENARIOS}）。</p>
 *
 * <p><b>权威真件名只是登记，不是调用点</b>：{@link #authority()} 供证据件与文档对账
 * "该步由谁裁决"，本包真实调用全部经注入的真件对象完成；本枚举零行为、零映射表外逻辑。</p>
 *
 * <p><b>构造期自校</b>：{@link #assertTotalOrder()} 证明六值位次 1..6 连续无洞、
 * 每值至少挂一枚在册节点或阶段——静态初始化即验，不留到运行期。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
public enum DemoStage {

    /** 步① 演示问设备故障：主链入口段（节点 {@code AUTHZ}+{@code CLASSIFY}）。 */
    FAULT_QUERY("演示问设备故障", 1,
            List.of("com.zl.d74.workflow.mainline.WorkflowMainline#run"),
            EnumSet.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY),
            EnumSet.of(MainlinePhase.INPUT_VALIDATE, MainlinePhase.INTENT_CLASSIFY)),

    /** 步② 检索证据：主链检索段（节点 {@code CONTEXT_LOAD}+{@code RETRIEVE}）。 */
    EVIDENCE_RETRIEVAL("检索证据", 2,
            List.of("com.zl.d74.workflow.mainline.WorkflowMainline#run",
                    "com.zl.d74.rag.service.RagRetrievalService"),
            EnumSet.of(WorkflowNode.CONTEXT_LOAD, WorkflowNode.RETRIEVE),
            EnumSet.of(MainlinePhase.EVIDENCE_RETRIEVAL)),

    /** 步③ 查询设备/工单：只读工具面（无主链节点，属工具域独立调用）。 */
    DEVICE_TICKET_LOOKUP("查询设备/工单", 3,
            List.of("com.zl.d74.tool.ToolInvokeService#invoke",
                    "get_device_status / query_ticket"),
            EnumSet.noneOf(WorkflowNode.class),
            EnumSet.of(MainlinePhase.EVIDENCE_RETRIEVAL)),

    /** 步④ 创建草稿：受限写面（{@code create_ticket_draft}，只产 PENDING_APPROVAL）。 */
    DRAFT_CREATE("创建草稿", 4,
            List.of("com.zl.d74.tool.ToolInvokeService#invoke",
                    "com.zl.d74.tool.adapter.CreateTicketDraftToolAdapter"),
            EnumSet.of(WorkflowNode.RISK_GATE, WorkflowNode.EMIT),
            EnumSet.of(MainlinePhase.ANSWER_GENERATION)),

    /** 步⑤ 人工审批：治理段（主链 {@code APPROVAL} 只回显，真实裁决权威在审批 API 链）。 */
    HUMAN_APPROVAL("人工审批", 5,
            List.of("com.zl.d74.tool.approval.TicketApprovalService#approve"),
            EnumSet.of(WorkflowNode.APPROVAL),
            EnumSet.of(MainlinePhase.GOVERNANCE)),

    /** 步⑥ 完成/驳回：终态核对段（草稿态轴+状态轴+审批行数三方对账，节点 {@code AUDIT} 同位）。 */
    RESOLVE("完成/驳回", 6,
            List.of("com.zl.d74.tool.draft.TicketDraftRepository#findByKey",
                    "com.zl.d74.workflow.state.WorkflowStateRepository#findByRunId"),
            EnumSet.of(WorkflowNode.AUDIT),
            EnumSet.of(MainlinePhase.GOVERNANCE));

    /** 在册阶段宽度（测试锚点：必须等于 {@code values().length}）。 */
    public static final int WIDTH = 6;

    private final String label;
    private final int order;
    private final List<String> authority;
    private final Set<WorkflowNode> nodes;
    private final Set<MainlinePhase> phases;

    DemoStage(String label, int order, List<String> authority,
              Set<WorkflowNode> nodes, Set<MainlinePhase> phases) {
        this.label = label;
        this.order = order;
        this.authority = List.copyOf(authority);
        this.nodes = Collections.unmodifiableSet(nodes);
        this.phases = Collections.unmodifiableSet(phases);
    }

    /** 机器码即枚举名（全仓同形纪律）。 */
    public String code() {
        return name();
    }

    /** 中文标签（仅文档与演示话术，禁作机器码）。 */
    public String label() {
        return label;
    }

    /** 位次，从 1 起连续；单调判定用本值，不用 {@code ordinal()}。 */
    public int order() {
        return order;
    }

    /** 权威真件登记（单点声明；验收证据件据此说明"该步由谁裁决"）。 */
    public List<String> authority() {
        return authority;
    }

    /** 投影回拓扑轴（只读，允许空集——{@link #DEVICE_TICKET_LOOKUP} 属工具域独立调用）。 */
    public Set<WorkflowNode> nodes() {
        return nodes;
    }

    /** 投影回阶段轴（只读，非空）。 */
    public Set<MainlinePhase> phases() {
        return phases;
    }

    /** 全部阶段的节点投影并集是否覆盖除工具域外的在册节点（自校用，禁外部当行为用）。 */
    public static List<DemoStage> inOrder() {
        return List.of(FAULT_QUERY, EVIDENCE_RETRIEVAL, DEVICE_TICKET_LOOKUP,
                DRAFT_CREATE, HUMAN_APPROVAL, RESOLVE);
    }

    /**
     * 构造期闭合自校：宽度=6、位次 1..6 无空洞无重复、阶段轴非空、
     * 六阶段对拓扑轴的投影并集不含未登记节点（即每个被投影的节点都是在册 8 值之一——
     * 类型面已保证，此处只查"引用集非空性一致"）。
     */
    public static String assertTotalOrder() {
        if (WIDTH != values().length) {
            throw new IllegalStateException("D74ACC_DEF_STAGE_WIDTH: WIDTH=" + WIDTH
                    + "，实枚=" + values().length);
        }
        Set<Integer> seenOrders = new LinkedHashSet<>();
        for (DemoStage s : values()) {
            if (s.order < 1 || s.order > WIDTH || !seenOrders.add(s.order)) {
                throw new IllegalStateException("D74ACC_DEF_STAGE_ORDER: " + s + " order=" + s.order);
            }
            if (s.phases.isEmpty()) {
                throw new IllegalStateException("D74ACC_DEF_STAGE_NO_PHASE: " + s);
            }
            if (s.authority.isEmpty()) {
                throw new IllegalStateException("D74ACC_DEF_STAGE_NO_AUTHORITY: " + s);
            }
        }
        List<DemoStage> ordered = inOrder();
        if (ordered.size() != WIDTH) {
            throw new IllegalStateException("D74ACC_DEF_STAGE_LIST_WIDTH");
        }
        int previous = 0;
        for (DemoStage s : ordered) {
            if (s.order <= previous) {
                throw new IllegalStateException("D74ACC_DEF_STAGE_LIST_NOT_ASC");
            }
            previous = s.order;
        }
        return "OK";
    }

    static {
        assertTotalOrder();
    }
}
