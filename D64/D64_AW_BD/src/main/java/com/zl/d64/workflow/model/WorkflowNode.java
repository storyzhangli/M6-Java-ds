package com.zl.d64.workflow.model;

/**
 * 工作流节点身份（D64 净新增，封闭枚举，8 值）。
 *
 * <p><b>定位</b>：本枚举是「Workflow 侧的节点标识」，不是状态、不是结论、不是对外码。
 * 三条纪律（任务书 §3 BR-1／§4）：</p>
 * <ol>
 *   <li>节点集合与后继关系由 {@code WorkflowDefinition} 的代码常量表定序，
 *       <b>不得</b>由模型输出决定（模型只能出现在 {@link #RETRIEVE}／{@link #EMIT}
 *       两节点的<b>内部实现</b>里）；</li>
 *   <li>本枚举<b>不映射</b>任何既有对外契约字段的取值域——它与
 *       {@code ToolStatus}/{@code RagStatus}/{@code TicketDraftStatus}
 *       正交（那三件是「一次调用的结果态」，本件是「链路上的位置」）；</li>
 *   <li>扩值即改契约：任何新增节点必须同时给出四要素契约（
 *       {@code WorkflowContracts}）、状态落点与审计行，否则
 *       {@code WorkflowContractTest} 的「节点集＝契约集」判据即红。</li>
 * </ol>
 *
 * <p>机器码口径沿用全仓既有约定（{@code ToolReasonCode#code()}／
 * {@code TicketDraftStatus#code()} 同形）：{@code code() == name()}，
 * 台账、机读件与测试断言共用单一来源，禁第二处字面量。</p>
 */
public enum WorkflowNode {

    /** N1 鉴权：服务端可信身份与角色闸；唯一权威＝{@code AccessGuard#require()}。 */
    AUTHZ("鉴权", 1),

    /**
     * N2 问题分类：设备事实抽取＋澄清判定＋工单分类候选；唯一权威＝{@code equipment} 三件套。
     *
     * <p><b>位次依据（实测，非任务书表述）</b>：{@code EquipmentChatService#chatLocked}
     * 的实际顺序是 L88 历史窗口读取 → L90 {@code extract} → L91 {@code assess}
     * → L93 {@code candidateExtractor.extract} → L95-96 模板解析 → L98 {@code prepare}。
     * 即"分类"发生在"会话绑定落库"之前，故本件把 CLASSIFY 置于 CONTEXT_LOAD 之前；
     * 任务书 §4 表格的 6→8 节点表述以本件为准（差异已登记，见交付物② §0）。</p>
     */
    CLASSIFY("问题分类", 2),

    /** N3 上下文装载：模板解析＋会话绑定＋轮次落库（含写侧）；唯一权威＝{@code RoleConversationService#prepare}。 */
    CONTEXT_LOAD("上下文装载", 3),

    /** N4 证据检索：检索＋证据评估门禁；唯一权威＝{@code RagRetrievalService}／{@code EvidenceAssessmentService}。 */
    RETRIEVE("证据检索", 4),

    /** N5 风险判断：风险档／副作用／预算／越权四闸的合取判定；唯一权威＝{@code ToolCatalog}。 */
    RISK_GATE("风险判断", 5),

    /** N6 回答／工单草稿：生成＋生成后校验，或受控写草稿（只产待审态）；权威＝{@code GenerationService}／{@code CreateTicketDraftToolAdapter}。 */
    EMIT("回答或工单草稿", 6),

    /** N7 审批：人工裁决与幂等重放；唯一权威＝{@code TicketApprovalService}（模型与 MCP 面结构不可达）。 */
    APPROVAL("审批", 7),

    /** N8 审计落账：链路终态与节点轨迹入账；唯一权威＝{@code tool.audit} 台账族，本代新增表为观测副本非判定权威。 */
    AUDIT("审计落账", 8);

    /** 在册序（链路位置，从 1 起，与 {@code WorkflowDefinition#nodesInOrder()} 同序）。 */
    private final int position;

    private final String description;

    WorkflowNode(String description, int position) {
        this.description = description;
        this.position = position;
    }

    /** 机器码即枚举名（全仓同形纪律）。 */
    public String code() {
        return name();
    }

    public int position() {
        return position;
    }

    public String description() {
        return description;
    }
}
