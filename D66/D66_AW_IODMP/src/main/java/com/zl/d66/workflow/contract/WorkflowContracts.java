package com.zl.d66.workflow.contract;

import com.zl.d66.access.AuthContext;
import com.zl.d66.conversation.RoleConversationService;
import com.zl.d66.dto.ChatRequest;
import com.zl.d66.equipment.EquipmentFacts;
import com.zl.d66.equipment.model.EquipmentTicketCandidate;
import com.zl.d66.rag.model.AssembledContext;
import com.zl.d66.rag.model.EvidenceAssessment;
import com.zl.d66.rag.model.RagResponse;
import com.zl.d66.tool.ToolDefinitionSpec;
import com.zl.d66.tool.ToolFailureKind;
import com.zl.d66.tool.ToolInvocationRequest;
import com.zl.d66.tool.approval.TicketApprovalResult;
import com.zl.d66.tool.audit.ToolCallLedgerEntry;
import com.zl.d66.workflow.contract.WorkflowNodeContract;
import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.model.WorkflowStage;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 八节点四要素契约表（交付物②的唯一机读来源）。
 *
 * <p><b>本表来自实测而非设计意图</b>：每行的权威位点、形参、写侧与否均取自
 * {@code M6-Java-ds\D66\D66_AW_IODMP\src\main\java} 现读结果。关键锚点（本轮 javap ＋ 现读核到）：
 * {@code EquipmentChatService#chatLocked:87}（L88 历史读取 → L90 extract → L91 assess →
 * L93 candidate → L95-96 resolveEnabledRoleTemplate → L98 prepare）、
 * {@code AccessGuard#require:25}／{@code #requireAdmin:34}、
 * {@code RagRetrievalService#retrieve:34}、{@code EvidenceAssessmentService#assess:61}、
 * {@code GenerationService#generate:50}、{@code ToolInvokeService#invoke:191}、
 * {@code ToolCatalog#get:364}、{@code TicketApprovalService#approve:94}、
 * {@code ToolCallLedger#write:29}。</p>
 *
 * <p><b>三条可被测试钉死的纪律</b>（{@code WorkflowContractTest}）：
 * ① 节点集＝本表键集＝{@link WorkflowNode} 全枚，无缺无余；
 * ② 每行 legalStages／failureCodes 为对应枚举的真子集，且审计节点必须含
 *    {@link WorkflowFailureCode#APPROVAL_AUDIT_UNAVAILABLE}（fail-closed 面）；
 * ③ 写侧节点（{@link #CONTEXT_LOAD}／{@link #EMIT}／{@link #APPROVAL}／{@link #AUDIT}）
 *    必须声明幂等键或在机制串中说明不可重放理由，禁"既写、又无键、还宣称可重放"。</p>
 *
 * <p><b>输出类型用 {@code Class<?>} 编译期引用</b>：一旦既有类改名或消失，本表直接编译失败，
 * 而不是运行到某条分支才暴露——这与 {@code ToolCatalog} 把契约错误压到装配期是同一条纪律。</p>
 */
public final class WorkflowContracts {

    // ==== N1 鉴权 ====
    public static final WorkflowNodeContract AUTHZ = new WorkflowNodeContract(
            WorkflowNode.AUTHZ,
            "鉴权（服务端可信身份与角色闸）",
            "AccessGuard#require",
            List.of(String.class),
            List.of("authorizationBearer"),
            AuthContext.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.DENIED, WorkflowStage.ARGS_INVALID),
            Set.of(WorkflowFailureCode.TOOL_DENIED_CONTEXT,
                    WorkflowFailureCode.TOOL_DENIED_SCOPE,
                    WorkflowFailureCode.TOOL_DENIED_ROLE,
                    // D66 DEC-05 乙续：主链 N1 先过场景白名单/长度门再过身份，
                    // 入参越门与身份缺失必须分码归因（同码会让运维把参数错误当越权事件）。
                    WorkflowFailureCode.TOOL_ARGS_INVALID),
            new WorkflowNodeContract.Repeatability(true, List.of(), Set.of(),
                    "纯读：Bearer → SHA-256 点查 two_auth_principal（PrincipalRepository.SELECT_BY_HASH），"
                            + "同凭据重放必得同一身份三轴集，零写侧。MCP 面同一判定走传输上下文键"
                            + "（McpBearerContext，端点与 CTX_KEY 均单源），禁在工具入参里自证身份。"));

    // ==== N2 问题分类 ====
    public static final WorkflowNodeContract CLASSIFY = new WorkflowNodeContract(
            WorkflowNode.CLASSIFY,
            "问题分类（事实抽取＋澄清判定＋工单分类候选）",
            "EquipmentCandidateExtractor#extract",
            List.of(List.class, String.class),
            List.of("userMessages", "latestMessage"),
            EquipmentTicketCandidate.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.CLARIFY_REQUIRED, WorkflowStage.TOOL_EMPTY,
                    WorkflowStage.ARGS_INVALID),
            // D66 DEC-05 乙：净新增 INTENT_CLASSIFY_FAILED——与 TOOL_ARGS_INVALID 分主体不互洗
            // （前者＝分类节点产不出可用意图，后者＝工具面入参门），语义边界见 MainlineReasonCode 注释。
            Set.of(WorkflowFailureCode.TOOL_ARGS_INVALID,
                    WorkflowFailureCode.INTENT_CLASSIFY_FAILED),
            new WorkflowNodeContract.Repeatability(true, List.of(), Set.of(),
                    "确定性规则集，零模型调用：extract(List<String>)→EquipmentFacts（EquipmentInformationExtractor:71），"
                            + "assess(facts)→Assessment（EquipmentClarificationPolicy:26），"
                            + "extract(facts, assessment, size)→EquipmentTicketCandidate（EquipmentCandidateExtractor:26）。"
                            + "同输入必得同输出、无外部状态，故重放安全且无需幂等键。"
                            + "scene 白名单闸在 requireEquipmentScene:253（仅两个在册 scene），越界即 ARGS_INVALID。"));

    // ==== N3 上下文装载（链路第一个写侧） ====
    public static final WorkflowNodeContract CONTEXT_LOAD = new WorkflowNodeContract(
            WorkflowNode.CONTEXT_LOAD,
            "上下文装载（模板解析＋会话绑定＋轮次落库）",
            "RoleConversationService#prepare",
            List.of(ChatRequest.class, String.class),
            List.of("enrichedRequest", "owner"),
            RoleConversationService.PreparedConversation.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.ARGS_INVALID, WorkflowStage.TOOL_ERROR),
            Set.of(WorkflowFailureCode.TOOL_ARGS_INVALID,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR),
            new WorkflowNodeContract.Repeatability(false, List.of(), Set.of(),
                    "写侧节点：prepare 同时完成会话绑定与 PENDING 用户消息落库"
                            + "（方法注释 L56 原话，实现 L66 startTurn）。本代不引入幂等键（键位属下一议题），"
                            + "故 replaySafe=false 如实登记——重入本节点会多落一条 PENDING 消息，"
                            + "唯一的合法重跑方式是新建一次 run，禁就地重试。"
                            + "另：requireOwnedSession:283 对「会话不存在」与「非本人归属」抛同一串"
                            + "（会话不存在或无权访问），本代不假装能区分，故该失败并入选 ARGS_INVALID "
                            + "而非 DENIED，此合并口径须在交付物② §5 显式外显。"));

    // ==== N4 证据检索 ====
    public static final WorkflowNodeContract RETRIEVE = new WorkflowNodeContract(
            WorkflowNode.RETRIEVE,
            "证据检索（召回＋充分性评估门禁）",
            "EvidenceAssessmentService#assess",
            List.of(List.class, EquipmentFacts.class),
            List.of("retrieved", "facts"),
            EvidenceAssessment.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.NO_HIT, WorkflowStage.NO_USABLE_CONTEXT,
                    WorkflowStage.EVIDENCE_CONFLICT, WorkflowStage.RETRIEVAL_FAILED,
                    WorkflowStage.TIMEOUT, WorkflowStage.TOOL_ERROR),
            Set.of(WorkflowFailureCode.NO_EVIDENCE,
                    WorkflowFailureCode.INSUFFICIENT_EVIDENCE,
                    WorkflowFailureCode.EVIDENCE_CONFLICT,
                    WorkflowFailureCode.TOOL_DENIED_SCOPE,
                    WorkflowFailureCode.TOOL_TIMEOUT,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR,
                    WorkflowFailureCode.TOOL_DATA_UNAVAILABLE),
            new WorkflowNodeContract.Repeatability(true, List.of(),
                    Set.of(ToolFailureKind.TIMEOUT, ToolFailureKind.UPSTREAM_ERROR,
                            ToolFailureKind.RATE_LIMITED),
                    "召回在 RagRetrievalService#retrieve:34（向量/关键词读），评估门禁在 assess:61，两段皆只读，"
                            + "重放不改库面；可重跑条件＝链预算有余量（ToolInvokeService#chainBudget:912 单点判定）。"
                            + "NO_HIT／NO_USABLE_CONTEXT／EVIDENCE_CONFLICT 三态互斥且均为受控返回："
                            + "禁把零命中改写成检索失败，也禁把互斥证据择一洗白（任务书 §13 死路 6）。"));

    // ==== N5 风险判断 ====
    public static final WorkflowNodeContract RISK_GATE = new WorkflowNodeContract(
            WorkflowNode.RISK_GATE,
            "风险判断（风险档×副作用×预算×越权四闸合取）",
            "ToolCatalog#get",
            List.of(ToolInvocationRequest.class),
            List.of("toolName", "arguments", "context"),
            ToolDefinitionSpec.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.DENIED, WorkflowStage.ARGS_INVALID,
                    WorkflowStage.UNSUPPORTED, WorkflowStage.TIMEOUT),
            Set.of(WorkflowFailureCode.TOOL_DENIED_CONTEXT,
                    WorkflowFailureCode.TOOL_DENIED_SCOPE,
                    WorkflowFailureCode.TOOL_DENIED_ROLE,
                    WorkflowFailureCode.TOOL_ARGS_INVALID,
                    WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN),
            new WorkflowNodeContract.Repeatability(true, List.of(), Set.of(),
                    "纯判定，零写、零模型：风险档与副作用成对（ToolCatalog:105 R3 拒载／:111 R4↔DB_WRITE 成对）、"
                            + "字段白名单与 schema 双向等集（:254/:260/:264）、审批动词拒载（:57-58/:271）"
                            + "全部读已在册契约，本节点不新增任何判据。UNSUPPORTED＝契约未登记该工具名，"
                            + "此时禁降级放行（fail-closed）。本枚按 DEC-09 乙 以只读工具 assess_request_risk "
                            + "暴露到 MCP 面，转调本判定、不复制判定逻辑（零第二套逻辑，由 V5-G8 与 "
                            + "McpSurfaceNoSecondLogicTest 共同守）。"));

    // ==== N6 回答／工单草稿 ====
    public static final WorkflowNodeContract EMIT = new WorkflowNodeContract(
            WorkflowNode.EMIT,
            "回答或工单草稿（生成＋生成后校验／受控写草稿）",
            "GenerationService#generate",
            List.of(AssembledContext.class, String.class),
            List.of("context", "query"),
            RagResponse.class,
            Set.of(WorkflowStage.ANSWERED, WorkflowStage.GENERATION_FAILED,
                    WorkflowStage.PENDING_APPROVAL, WorkflowStage.NO_USABLE_CONTEXT,
                    WorkflowStage.TIMEOUT, WorkflowStage.TOOL_ERROR),
            Set.of(WorkflowFailureCode.GENERATION_VALIDATION_FAILED,
                    WorkflowFailureCode.TOOL_TIMEOUT,
                    // D66 DEC-05 乙：模型侧超时单列一枚，主体是生成阶段的模型截止（非工具预算闸）
                    WorkflowFailureCode.MODEL_TIMEOUT,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR,
                    WorkflowFailureCode.TOOL_DATA_UNAVAILABLE),
            new WorkflowNodeContract.Repeatability(true, List.of("draftId"),
                    Set.of(ToolFailureKind.TIMEOUT, ToolFailureKind.UPSTREAM_ERROR),
                    "两轨分治。回答轨：GenerationService#generate:50 含一次受控模型调用，不保证逐字重放，"
                            + "故其重跑等价性只断言终态轴一致（状态＋决策＋引用存在性），不断言内容字节等。"
                            + "写轨：create_ticket_draft 以 draftId＝\"DR-\"＋sha256(稳定字段) 前 32 位为天然幂等键"
                            + "（TicketDraftIdempotencyPolicy 在册），同键同载荷命中现值、同键异载荷冲突；"
                            + "且工具面结构上只能产出 PENDING_APPROVAL——APPROVED／REJECTED 仅审核 API 可写。"));

    // ==== N7 审批（人工节点） ====
    public static final WorkflowNodeContract APPROVAL = new WorkflowNodeContract(
            WorkflowNode.APPROVAL,
            "审批（人工裁决＋幂等重放＋审计链）",
            "TicketApprovalService#approve",
            List.of(String.class),
            List.of("tenantId", "approverUserId", "draftId", "decision", "comment", "idempotencyKey"),
            TicketApprovalResult.class,
            Set.of(WorkflowStage.PENDING_APPROVAL, WorkflowStage.APPROVED, WorkflowStage.REJECTED,
                    WorkflowStage.EXPIRED, WorkflowStage.DENIED, WorkflowStage.ARGS_INVALID),
            Set.of(WorkflowFailureCode.APPROVAL_ARGS_INVALID,
                    WorkflowFailureCode.APPROVAL_IDEMPOTENCY_CONFLICT,
                    WorkflowFailureCode.APPROVAL_TICKET_EXPIRED,
                    WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE,
                    WorkflowFailureCode.TOOL_DENIED_ROLE),
            new WorkflowNodeContract.Repeatability(true,
                    List.of("tenantId", "draftId", "idempotencyKey"),
                    Set.of(ToolFailureKind.DUPLICATE),
                    "人工节点：工作流只能等待与回显，不得自动批准（DEC-01 甲）。重放口径取已在册策略——"
                            + "同键同载荷＝重放现值（APPROVAL_IDEMPOTENT_REPLAY），同键异载荷＝409 冲突，"
                            + "终态后再写＝APPROVAL_ALREADY_DECIDED；EXPIRED 只允许以视图态出现，"
                            + "写路径落 EXPIRED 即缺陷（须同时外显 storedStatus 与 viewStatus）。"
                            + "本节点对模型与 MCP 面结构不可达：审批动词命中 ToolCatalog#APPROVAL_VERB_TOKENS:57-58 即拒载。"));

    // ==== N8 审计落账 ====
    public static final WorkflowNodeContract AUDIT = new WorkflowNodeContract(
            WorkflowNode.AUDIT,
            "审计落账（链路终态与节点轨迹入账）",
            "ToolCallLedger#write",
            List.of(ToolCallLedgerEntry.class),
            List.of("entry"),
            boolean.class,
            Set.of(WorkflowStage.TOOL_OK, WorkflowStage.TOOL_ERROR),
            Set.of(WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE),
            new WorkflowNodeContract.Repeatability(false, List.of(), Set.of(),
                    "追加式台账（ToolCallLedger#write:29，synchronized boolean）：重入即多一行，"
                            + "故 replaySafe=false 且无幂等键。链路级不变量由 WorkflowEngine 强制——"
                            + "每条 run 恰好执行本节点一次且必须是最后一步。写失败一律上报 "
                            + "APPROVAL_AUDIT_UNAVAILABLE 并使整链失败（fail-closed），禁静默放过；"
                            + "本代 two_workflow_run 表只是该台账的观测副本，不是判定权威。"));

    /** 在册序表（键＝节点，禁 Set 迭代序漂移；LinkedHashMap 保装配序，导出前冻结）。 */
    private static final Map<WorkflowNode, WorkflowNodeContract> TABLE = build();

    private WorkflowContracts() {
    }

    private static Map<WorkflowNode, WorkflowNodeContract> build() {
        Map<WorkflowNode, WorkflowNodeContract> m = new LinkedHashMap<>();
        for (WorkflowNodeContract c : List.of(AUTHZ, CLASSIFY, CONTEXT_LOAD, RETRIEVE, RISK_GATE,
                EMIT, APPROVAL, AUDIT)) {
            if (m.put(c.node(), c) != null) {
                throw new IllegalStateException("WF_CONTRACT_DUPLICATED: " + c.node());
            }
        }
        return Map.copyOf(m);
    }

    /** 全部契约，按 {@link WorkflowNode#position()} 升序（唯一对外取用序）。 */
    public static List<WorkflowNodeContract> all() {
        return Arrays.stream(WorkflowNode.values())
                .sorted(Comparator.comparingInt(WorkflowNode::position))
                .map(WorkflowContracts::of)
                .toList();
    }

    /** 单点取用：缺登记即抛，禁返回 null 让上层各自兜底成第二口径。 */
    public static WorkflowNodeContract of(WorkflowNode node) {
        WorkflowNodeContract c = TABLE.get(node);
        if (c == null) {
            throw new IllegalStateException("WF_CONTRACT_MISSING: " + node);
        }
        return c;
    }

    /** 在册节点数（测试与文档对账用的单一来源）。 */
    public static int size() {
        return TABLE.size();
    }
}
