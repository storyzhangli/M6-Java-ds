package com.zl.d72.workflow.state;

import com.zl.d72.workflow.state.WorkflowStateMachine;
import com.zl.d72.workflow.state.WorkflowStateTransitions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 执行生命周期状态轴（任务书 §2.1； 净新增第三轴，封闭 8 值）。
 *
 * <p><b>三轴正交，不合并</b>（DEC-03 甲）：{@code WorkflowVerdict}（路由结论 6 值）与
 * {@code WorkflowStage}（链路阶段 18 值）已由 D64 冻结，二者都<b>不描述</b>「这次执行现在
 * 处在上层的哪一步、还能不能被推进」。若复用 {@code WorkflowStage} 当状态载体
 * （DEC-03 乙），迁移矩阵会膨胀到 18×18＝324 格，且「终态」判定要从 18 值里挑——
 * 同一语义出现两套口径，属任务书 §13 死路 6。故本轴只表达生命周期：</p>
 *
 * <pre>
 *   非终态 4 枚：CREATED / RUNNING / WAITING_INPUT / WAITING_APPROVAL
 *   终态   4 枚：SUCCEEDED / FAILED / CANCELLED / EXPIRED（出边集恒空，见 {@link #terminal()}）
 * </pre>
 *
 * <p><b>跨代禁名自证</b>：本枚举<b>不得</b>命名为 {@code KnowledgeDocumentStatus}
 * 的 4 值域（PENDING/PROCESSING/COMPLETED/FAILED，知识文档域，扫描件 §8），
 * 也不得复用 {@code TicketDraftStatus} 的字面量集——同名异域是本仓已登记的红线。
 * 值面唯一重合是 {@code FAILED}（业务通用词），不构成引用关系，
 * 由 {@code WorkflowStateHygieneTest} 断言本包不 import 那两个枚举。</p>
 *
 * <p><b>零凭据面</b>（DEC-08 实质读法）：本枚举只有标识与文案，没有任何 token／口令／
 * 凭据摘要，也不携带 Prompt 文本槽位。</p>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
public enum WorkflowRunState {

    /** 状态行已建，尚未推进任何节点（唯一入口态，由 {@code Recorder.initial} 产生）。 */
    CREATED(false, 1, "状态行已建，尚未推进任何节点"),

    /** 正在 {@code current_node} 上执行；允许自环，守卫见 {@link WorkflowStateMachine}（DEC-09）。 */
    RUNNING(false, 2, "正在 current_node 上执行"),

    /** 结论为 {@code CLARIFY}，等待用户补充输入后回到 RUNNING。 */
    WAITING_INPUT(false, 3, "等待用户补充输入"),

    /** 已出工单草稿，等待审批（D64 图面 EMIT→APPROVAL 之间）。 */
    WAITING_APPROVAL(false, 4, "已出草稿，等待审批"),

    /** 正常收口：与 D64 I2「审计必须落账」同义，落库时 {@code current_node} 必须为 AUDIT。 */
    SUCCEEDED(true, 5, "AUDIT 步完成，正常收口"),

    /** 节点失败终态；{@code error_code} 必填非空（R5）。 */
    FAILED(true, 6, "节点失败，携带 error_code"),

    /** 主动取消终态，不得再推进。 */
    CANCELLED(true, 7, "调用方主动取消"),

    /** 超时／审批窗口失效终态。 */
    EXPIRED(true, 8, "执行超时或审批窗口失效");

    /** 状态轴基数（供矩阵口径断言，禁在测试里硬编 8）。 */
    public static final int WIDTH = 8;

    /** 库面 {@code state} 列宽（VARCHAR(32)，与 DDL 同值，超长即拒）。 */
    public static final int MAX_CODE_LENGTH = 32;

    private final boolean terminal;
    private final int seq;
    private final String description;

    WorkflowRunState(boolean terminal, int seq, String description) {
        this.terminal = terminal;
        this.seq = seq;
        this.description = description;
    }

    /** 机器码即枚举名，逐字落库，禁另立小写口径。 */
    public String code() {
        return name();
    }

    /** 是否终态（终态出边集恒空集，见 {@link WorkflowStateTransitions#legalSuccessors}）。 */
    public boolean terminal() {
        return terminal;
    }

    /** 台账展示序（1..8 连续无空洞，由 {@code WorkflowStateTransitionsTest} 断言）。 */
    public int seq() {
        return seq;
    }

    public String description() {
        return description;
    }

    /** 非终态清单（4 枚，声明序）。 */
    public static List<WorkflowRunState> openStates() {
        List<WorkflowRunState> out = new ArrayList<>(4);
        for (WorkflowRunState s : values()) {
            if (!s.terminal) {
                out.add(s);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** 终态清单（4 枚，声明序）。 */
    public static List<WorkflowRunState> terminalStates() {
        List<WorkflowRunState> out = new ArrayList<>(4);
        for (WorkflowRunState s : values()) {
            if (s.terminal) {
                out.add(s);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * 严格解析：仅接受与枚举名<b>逐字相同</b>的输入。
     *
     * <p>禁大小写宽容、禁 trim 后匹配——库面脏值（如 {@code running}）必须显式失败，
     * 否则读侧会把「未知状态」洗成合法状态（沿 {@code TicketApprovalIdempotencyPolicy
     #decisionOf} 的封闭解析纪律，但比它更严：本轴连大小写宽容都不给）。</p>
     */
    public static WorkflowRunState of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: state 不可为 null");
        }
        for (WorkflowRunState s : values()) {
            if (s.name().equals(raw)) {
                return s;
            }
        }
        throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: state 取值不在封闭集内"
                + "（输入长度=" + raw.length() + "，大写化后是否命中="
                + matchesIgnoreCase(raw) + "）");
    }

    private static boolean matchesIgnoreCase(String raw) {
        for (WorkflowRunState s : values()) {
            if (s.name().equalsIgnoreCase(raw.trim().isEmpty() ? raw : raw.toUpperCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }
}
