package com.zl.d74.workflow.acceptance;

import com.zl.d74.workflow.eval.EvalCategory;

/**
 * 阶段验收场景（D74 净新增，封闭枚举 7 值＝任务书「测试与质量」七项逐一对齐）。
 *
 * <p><b>与 {@link EvalCategory} 的关系是"引用"，不是"替代"</b>：评测集六类
 * （NORMAL／LOW_CONFIDENCE_CLARIFY／NO_EVIDENCE／PERMISSION_DENIED／TOOL_ERROR／
 * APPROVAL_REJECTED）是 <b>replay 判定域</b>（期望数据在 jsonl，判题在
 * {@code EvalReplayRunner}）；本件是 <b>真实组件端到端验收域</b>（判题在
 * {@code WorkflowStageAcceptanceService} 的在册决策表）。两套判据不互洗——
 * 本件每值经 {@link #evalCategory()} 指回一枚既有权威类别（或 {@code null}＋
 * 申报原因），杜绝"同一场景在工作流里存在两个名字"的第二口径。</p>
 *
 * <p><b>七值对任务书</b>：正常＝HAPPY；无证据＝NO_EVIDENCE；越权＝UNAUTHORIZED；
 * 工具失败＝TOOL_FAILURE；超时＝TIMEOUT；重复执行＝DUPLICATE_EXECUTION；
 * 审批拒绝＝APPROVAL_REJECTED。其中 DUPLICATE_EXECUTION 在评测集六类之外
 * （幂等轴属 D66 在册主题，非 eval 类别），故其 {@link #evalCategory()} 为
 * {@code null}，映射以 {@link #idempotencyAxis()} 登记——这不是"没对上"，
 * 是权威来源不同，证据件与本注释互为对账锚。</p>
 *
 * <p><b>在册 eval 关联</b>：{@link #evalRefs()} 登记该场景复用的 workflow-eval.jsonl
 * 例号（观察面衔接，非判题依赖），验收报告机读行带此引用，便于把「真实链路验收」
 * 与「数据资产回放」两份结果并排核对。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
public enum AcceptanceScenario {

    /** 正常六步全链：问故障→有证据→查得到→草稿成→ADMIN 批准→APPROVED 终态。 */
    HAPPY("正常全链", EvalCategory.NORMAL,
            new String[]{"WWE-01", "WWE-02", "WWE-03", "WWE-04"},
            "无（正向臂）"),

    /** 无证据：检索零命中受控收口（≠失败、≠无权限），后续步按前置缺席 BLOCKED。 */
    NO_EVIDENCE("无证据", EvalCategory.NO_EVIDENCE,
            new String[]{"WWE-09", "WWE-10"},
            "无（受控收口臂）"),

    /** 越权：主链鉴权臂拒＋非 ADMIN 审批被拒两条子臂，状态轴不得推进。 */
    UNAUTHORIZED("越权", EvalCategory.PERMISSION_DENIED,
            new String[]{"WWE-13", "WWE-15", "WWE-22"},
            "无（闸拒臂）"),

    /** 工具失败：只读查询/建稿端口异常，受控失败码可见，禁伪装 EMPTY。 */
    TOOL_FAILURE("工具失败", EvalCategory.TOOL_ERROR,
            new String[]{"WWE-20"},
            "无（上游错误臂）"),

    /** 超时：工具面预算超时（主体＝一次调用超预算；与 MODEL_TIMEOUT 互不隐含）。 */
    TIMEOUT("超时", EvalCategory.TOOL_ERROR,
            new String[]{"WWE-17", "WWE-18", "WWE-19"},
            "无（预算闸臂）"),

    /** 重复执行：同键建稿复用同一 draftId＋同决策审批幂等回显，行数与状态不漂移。 */
    DUPLICATE_EXECUTION("重复执行", null,
            new String[]{"WWE-24"},
            "com.zl.d74.tool.draft.TicketApprovalIdempotencyPolicy / TicketDraftIdempotencyPolicy"),

    /** 审批拒绝：REJECT+comment 生效，草稿终态 REJECTED，终态不可逆核对。 */
    APPROVAL_REJECTED("审批拒绝", EvalCategory.APPROVAL_REJECTED,
            new String[]{"WWE-21", "WWE-23", "WWE-24"},
            "无（驳回臂）");

    private final String label;
    private final EvalCategory evalCategory;
    private final String[] evalRefs;
    private final String idempotencyAxis;

    AcceptanceScenario(String label, EvalCategory evalCategory,
                       String[] evalRefs, String idempotencyAxis) {
        this.label = label;
        this.evalCategory = evalCategory;
        this.evalRefs = evalRefs.clone();
        this.idempotencyAxis = idempotencyAxis;
    }

    /** 机器码即枚举名（全仓同形纪律）。 */
    public String code() {
        return name();
    }

    public String label() {
        return label;
    }

    /** 引用的既有权威类别；{@code null}＝该场景在评测集六类之外（见类注释申报）。 */
    public EvalCategory evalCategory() {
        return evalCategory;
    }

    /** 复用的评测集例号（只读快照；观察面衔接，非判题依赖）。 */
    public String[] evalRefs() {
        return evalRefs.clone();
    }

    /** 幂等轴登记（仅 DUPLICATE_EXECUTION 非「无」）。 */
    public String idempotencyAxis() {
        return idempotencyAxis;
    }

    /** 场景宽度（测试锚点）。 */
    public static final int WIDTH = 7;

    /** 构造期自校：七值齐、evalRefs 均落在 WWE-01..WWE-24 在册域内。 */
    public static String assertTotal() {
        if (WIDTH != values().length) {
            throw new IllegalStateException("D74ACC_DEF_SCENARIO_WIDTH: 实枚=" + values().length);
        }
        for (AcceptanceScenario s : values()) {
            for (String ref : s.evalRefs) {
                if (ref == null || !ref.matches("WWE-\\d{2}")) {
                    throw new IllegalStateException("D74ACC_DEF_EVALREF_SHAPE: " + s + " -> " + ref);
                }
                int n = Integer.parseInt(ref.substring(4));
                if (n < 1 || n > 24) {
                    throw new IllegalStateException("D74ACC_DEF_EVALREF_DOMAIN: " + ref);
                }
            }
        }
        return "OK";
    }

    static {
        assertTotal();
    }
}
