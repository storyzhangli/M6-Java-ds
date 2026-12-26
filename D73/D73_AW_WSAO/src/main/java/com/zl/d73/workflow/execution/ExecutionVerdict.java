package com.zl.d73.workflow.execution;

/**
 * 执行记录判定轴（ 代新增：执行记录与持久化状态）。
 *
 * <p><b>本件解决的真问题</b>：D65 交付的状态轴（{@code two_workflow_state}）与 D66 交付的
 * 步序轴（{@code two_mainline_step}）、D64 交付的运行台账轴（{@code two_workflow_run}）
 * 三轨各自成立，但<b>没有任何一处在册件把「一个 run 到底走到哪、还缺什么、能不能再动」
 * 合成一个可判定的对象</b>。进程重启后尤其明显：状态行还在 {@code RUNNING}，
 * 但执行它的线程早已消失——此时"未完成"既是事实也是风险，必须可枚举、可定性。</p>
 *
 * <p><b>为什么是封闭枚举而不是 {@code boolean} 组合</b>：判定结果要进证据件与测试断言，
 * 布尔组合会让「为什么是这个结论」不可机读。本集六值与 §「判定序」一一对应，
 * {@code ExecutionRecordTest} 以 {@code values().length} 钉死枚数（全仓同纪律，
 * 见 {@code WorkflowStateEnumTest} 对 8 态／18 码的钉法）。</p>
 *
 * <p><b>判定序（先匹配先返回，禁并发交错式重排）</b>：
 * <ol>
 *   <li>终态且三轨一致 → {@link #TERMINAL_CONSISTENT}；</li>
 *   <li>终态但步序轴无一行 → {@link #TERMINAL_WITHOUT_STEPS}（收口了却没留执行痕迹）；</li>
 *   <li>非终态且节点轴与步序轴末位不符 → {@link #NODE_AXIS_DRIFT}（DEC-08 乙的自动修复被
 *       本代判为越权，故只定性为漂移）；</li>
 *   <li>非终态且陈旧（{@code updatedAt} 距时钟超阈值）→ {@link #STALE_UNFINISHED}；</li>
 *   <li>非终态且关联轴残缺（{@code session_id} 与 {@code draft_id} 双空）→
 *       {@link #ASSOCIATION_INCOMPLETE}；</li>
 *   <li>其余非终态 → {@link #IN_FLIGHT}（仍在执行，恢复器不得动作）。</li>
 * </ol>
 * 终态优先于漂移：终态行的节点轴差异属历史事实，改它等于改写已发生的执行史。</p>
 *
 * <p>机器码口径沿用全仓约定（{@code WorkflowNode#code()} 同形）：{@code code() == name()}，
 * 台账、机读件与测试断言共用单一来源，禁第二处字面量。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public enum ExecutionVerdict {

    /** 非终态、新鲜、节点轴对齐、关联轴齐备：正常在途，恢复器必须零动作。 */
    IN_FLIGHT(false, false, "非终态且步序未陈旧，判为在途，恢复器零动作"),

    /** 非终态但超陈旧闸：执行线程已消失，属本代唯一允许收口（→ EXPIRED）的情形。 */
    STALE_UNFINISHED(false, true, "非终态且 updatedAt 超陈旧闸，执行线程已不可信，允许收口 EXPIRED"),

    /** 非终态且关联轴双空（{@code session_id}／{@code draft_id}）：记录无法回到任何业务对象。 */
    ASSOCIATION_INCOMPLETE(false, false, "非终态但会话轴与工单轴双空，记录无法关联业务对象"),

    /** 状态轴 {@code current_node} 与步序轴末行 {@code node_code} 不符：只报不修（DEC-08 甲）。 */
    NODE_AXIS_DRIFT(false, false, "状态轴当前节点与步序轴末节点不一致，仅登记差异不修数据"),

    /** 终态且步序轴至少一行：完整执行记录，重启后只读回显。 */
    TERMINAL_CONSISTENT(true, false, "终态且步序轴有痕迹，记录完整，只读回显"),

    /** 终态但步序轴零行：收口了却没有执行痕迹，属账实不符（不推断为失败，只定性）。 */
    TERMINAL_WITHOUT_STEPS(true, false, "终态但步序轴零行，收口无执行痕迹，账实不符");

    /** 枚数闸值（现算自 {@link #values()}，供测试与交付物互检，非硬编）。 */
    public static final int WIDTH = values().length;

    private final boolean terminalVerdict;
    private final int actionable;
    private final String description;

    ExecutionVerdict(boolean terminalVerdict, boolean actionable, String description) {
        this.terminalVerdict = terminalVerdict;
        this.actionable = actionable ? 1 : 0;
        this.description = description;
    }

    /** 机读码＝枚举名（全仓单源纪律）。 */
    public String code() {
        return name();
    }

    /** 本判定是否针对终态行（终态行永不被恢复器改写）。 */
    public boolean terminalVerdict() {
        return terminalVerdict;
    }

    /** 是否属恢复器可动作集（本代唯一可动作值是 {@link #STALE_UNFINISHED}）。 */
    public boolean actionable() {
        return actionable == 1;
    }

    /** 中文释义（进证据件，禁在证据件里另写一套解释）。 */
    public String description() {
        return description;
    }
}
