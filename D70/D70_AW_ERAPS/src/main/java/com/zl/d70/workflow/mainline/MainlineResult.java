package com.zl.d70.workflow.mainline;

import com.zl.d70.access.AuthContext;
import com.zl.d70.conversation.RoleConversationService;
import com.zl.d70.dto.CitationDto;
import com.zl.d70.equipment.EquipmentClarificationPolicy;
import com.zl.d70.equipment.EquipmentFacts;
import com.zl.d70.equipment.model.EquipmentTicketCandidate;
import com.zl.d70.prompt.model.PromptTemplateEntity;
import com.zl.d70.rag.model.EvidenceAssessment;
import com.zl.d70.workflow.mainline.MainlineOutcome;
import com.zl.d70.workflow.mainline.MainlinePhase;
import com.zl.d70.workflow.mainline.MainlineState;
import com.zl.d70.workflow.mainline.MainlineStepRecord;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.model.WorkflowStage;
import com.zl.d70.workflow.model.WorkflowVerdict;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 主链一次 run 的结果（任务书 §2.4；交付物①的外显面与交付物③表格的数据源）。
 *
 * <p><b>{@link #chainLength()} 是本代链长断言的唯一锚点</b>：六臂链长（正向 7／越权 2／
 * 分类失败 3／需澄清 5／空检索 6／模型超时 7，另加工单轨 8）是任务书 §2.3 从
 * {@code WorkflowDefinition.TRANSITIONS} 现推的事实，不是可调参数。链长若漂，
 * 说明要么 decider 给错了裁决、要么拓扑被绕过——两者都必须红。</p>
 *
 * <p><b>结果轴与三轴同表</b>：{@link #outcome()}（业务可读结论）＋
 * {@link #finalVerdict()}/{@link #finalStage()}/{@link #finalFailureCode()}（末步三轴），
 * 让"链走完了没有"与"结论是什么"分开表达——{@code audited=true} 只说明账记上了，
 * 不说明答案给出来了；反之 {@code outcome=ANSWERED} 也不豁免审计面。</p>
 *
 * <p><b>状态槽位是只读投影</b>：{@link #state()} 暴露 {@link MainlineState} 供
 * {@code EquipmentChatService}（DEC-04 乙 接生产入口）组装响应体，
 * 消费侧只读，禁再改；本代响应体 16 参全部可从本结果取到，
 * 这是"主链是唯一产出路径"的结构证据（若仍需在主链外补算，即说明主链不完整）。</p>
 *
 * @param runId             链路标识
 * @param steps             逐节点步留痕（序即执行序，只读快照）
 * @param phases            阶段折叠序（去重相邻同段，交付物③"4＋1"判据）
 * @param outcome           业务可读结论（第五轴）
 * @param finalVerdict      末步裁决轴
 * @param finalStage        末步对外结论轴
 * @param finalFailureCode  末步失败码，{@code null}＝全链无失败
 * @param audited           是否完成审计落账（R5 fail-closed 判据）
 * @param state             步间累积态（只读投影，含调用计数面）
 * @author  项目迭代（确定性主流程实现）
 */
public record MainlineResult(String runId,
                             List<MainlineStepRecord> steps,
                             List<MainlinePhase> phases,
                             MainlineOutcome outcome,
                             WorkflowVerdict finalVerdict,
                             WorkflowStage finalStage,
                             WorkflowFailureCode finalFailureCode,
                             boolean audited,
                             MainlineState state) {

    public MainlineResult {
        requireText(runId, "ML_DEF_RESULT_BLANK: runId");
        Objects.requireNonNull(steps, "steps 不可为 null");
        Objects.requireNonNull(phases, "phases 不可为 null");
        Objects.requireNonNull(outcome, "outcome 不可为 null");
        Objects.requireNonNull(state, "state 不可为 null");
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("ML_DEF_RESULT_EMPTY: 空链不是一次 run 的结果");
        }
        steps = List.copyOf(steps);
        phases = List.copyOf(phases);
    }

    /** 链长（步数）——六臂链长断言锚点。 */
    public int chainLength() {
        return steps.size();
    }

    /** 拓扑轴序列（本代最直接的"步骤顺序"判据）。 */
    public List<WorkflowNode> nodeSequence() {
        List<WorkflowNode> nodes = new ArrayList<>(steps.size());
        for (MainlineStepRecord s : steps) {
            nodes.add(s.node());
        }
        return List.copyOf(nodes);
    }

    /** 阶段轴序列（含相邻重复段，与 {@link #phases()} 的折叠序相对）。 */
    public List<MainlinePhase> stepPhases() {
        List<MainlinePhase> list = new ArrayList<>(steps.size());
        for (MainlineStepRecord s : steps) {
            list.add(s.phase());
        }
        return List.copyOf(list);
    }

    /** 是否走完全部五段（正向与工单轨为 true；负向臂提前收口为 false）。 */
    public boolean reachedGovernance() {
        return !phases.isEmpty() && phases.get(phases.size() - 1) == MainlinePhase.GOVERNANCE;
    }

    /** 节点在本链中出现次数（ML-2 的"每节点至多一次"判据，重入由引擎挡在写盘前）。 */
    public int occurrences(WorkflowNode node) {
        int n = 0;
        for (MainlineStepRecord s : steps) {
            if (s.node() == node) {
                n++;
            }
        }
        return n;
    }

    /** 末步（链尾，恒为 {@code AUDIT}——由引擎不变量保证）。 */
    public MainlineStepRecord lastStep() {
        return steps.get(steps.size() - 1);
    }

    /** 指定节点的留痕，缺失返回 {@code null}（负向臂合法缺失，禁抛）。 */
    public MainlineStepRecord stepOf(WorkflowNode node) {
        for (MainlineStepRecord s : steps) {
            if (s.node() == node) {
                return s;
            }
        }
        return null;
    }

    /** 失败步序列（无失败即空表，空表不等于失败——本代判据沿用项目规范 §1.4）。 */
    public List<MainlineStepRecord> failedSteps() {
        List<MainlineStepRecord> list = new ArrayList<>();
        for (MainlineStepRecord s : steps) {
            if (s.failed()) {
                list.add(s);
            }
        }
        return List.copyOf(list);
    }

    // ==== 只读投影（消费侧入口，禁改） ====

    public AuthContext principal() {
        return state.principal();
    }

    public EquipmentFacts facts() {
        return state.facts();
    }

    public EquipmentClarificationPolicy.Assessment clarification() {
        return state.clarification();
    }

    public EquipmentTicketCandidate candidate() {
        return state.candidate();
    }

    public PromptTemplateEntity template() {
        return state.template();
    }

    public RoleConversationService.PreparedConversation prepared() {
        return state.prepared();
    }

    public EvidenceAssessment evidence() {
        return state.evidence();
    }

    public String answer() {
        return state.answer();
    }

    public String mode() {
        return state.mode();
    }

    public String model() {
        return state.model();
    }

    public Boolean mocked() {
        return state.mocked();
    }

    public List<CitationDto> citations() {
        return state.citations();
    }

    public int modelCalls() {
        return state.modelCalls();
    }

    public int retrievalCalls() {
        return state.retrievalCalls();
    }

    public int ledgerWrites() {
        return state.ledgerWrites();
    }

    public int stateAxisWrites() {
        return state.stateAxisWrites();
    }

    private static void requireText(String value, String message) {
        Objects.requireNonNull(value, message);
        if (value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }
}
