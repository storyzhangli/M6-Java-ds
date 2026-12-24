package com.zl.d71.workflow.eval;

import java.util.List;

/**
 * 评测样例的业务类别（封闭 6 值，D71 DEC-01 甲）。
 *
 * <p><b>为什么必须是封闭枚举而不是字符串</b>：本主题的判据是「首轮结果按类分桶」。
 * 若类别是自由串，写数据集的人可以随手造第 7 类，而汇总侧永远只认在册 6 类——
 * 分桶数与总数就会静默不等（D69 R2 的"台账写了但没人读"即同一失效形）。
 * 因此本枚举把「一类需要哪些判定轴」也钉在构造参数上：装载期即校验，
 * 缺轴的直接拒载，而不是等到回放时抛 {@code NullPointerException}。</p>
 *
 * <p><b>与 {@code e2e} 域的关系</b>（D71 DEC-02／DEC-03 甲）：{@code com.zl.d71.e2e} 是
 * D64 世代的检索/工具端到端评测面，其 {@code E2eScenario} 是任务书冻结枚（S01–S18，
 * 注释明写"实现期禁私改"）。本枚举属工作流域，与之<b>零耦合、零互推</b>：
 * 既不复用其枚值，也不因本代扩枚而去动那个冻结集。</p>
 *
 * @param seq         声明序（从 1 起，交付物分桶表的行序单源）
 * @param label       中文题面（只用于证据件展示，禁参与判定）
 * @param needsRoute  该类别是否必须给路由预期轴（六类全部为真：路由是共同入口）
 * @param needsFailure 该类别是否必须给失败恢复轴
 * @param needsApproval 该类别是否必须给审批轴
 * @param evidenceRequired 该类别是否要求证据断言为"必须命中"
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public enum EvalCategory {

    /** 正常收口：路由命中可执行分支、准入放行、证据在语料内可定位。 */
    NORMAL(1, "正常", true, false, false, true),

    /** 低置信澄清：档位落 LOW，必须走澄清轨且零派发。 */
    LOW_CONFIDENCE_CLARIFY(2, "低置信澄清", true, false, false, false),

    /** 无证据：语料内确无匹配文档，证据断言必须为"确无"。 */
    NO_EVIDENCE(3, "无证据", true, true, false, false),

    /** 权限失败：分支命中但准入未过（身份／作用域／角色／写面四闸之一）。 */
    PERMISSION_DENIED(4, "权限失败", true, false, false, false),

    /** 工具错误：检索之外的工具/模型侧失败，按在册恢复策略给出处置与收口态。 */
    TOOL_ERROR(5, "工具错误", true, true, false, false),

    /** 审批被拒族：草稿进入人工审批后驳回生效，或驳回动作本身被在册闸挡住（无权限／窗口失效／重复回显）。 */
    APPROVAL_REJECTED(6, "审批拒绝", true, false, true, false);

    /** 类别枚数（结构测试与交付物同源引用，禁各自硬编码）。 */
    public static final int WIDTH = 6;

    private final int seq;
    private final String label;
    private final boolean needsRoute;
    private final boolean needsFailure;
    private final boolean needsApproval;
    private final boolean evidenceRequired;

    EvalCategory(int seq, String label, boolean needsRoute, boolean needsFailure,
                 boolean needsApproval, boolean evidenceRequired) {
        this.seq = seq;
        this.label = label;
        this.needsRoute = needsRoute;
        this.needsFailure = needsFailure;
        this.needsApproval = needsApproval;
        this.evidenceRequired = evidenceRequired;
    }

    public int seq() {
        return seq;
    }

    public String label() {
        return label;
    }

    public boolean needsRoute() {
        return needsRoute;
    }

    public boolean needsFailure() {
        return needsFailure;
    }

    public boolean needsApproval() {
        return needsApproval;
    }

    /** 该类别是否要求"证据必须命中语料"（反向类别要求"确无"，两者都是硬断言）。 */
    public boolean evidenceRequired() {
        return evidenceRequired;
    }

    /** 声明序快照（分桶表行序单源）。 */
    public static List<EvalCategory> ordered() {
        return List.of(values());
    }

    /**
     * 数据集侧的宽松名解析（大小写不敏感，未知值抛错而非返回 {@code null}）。
     *
     * <p>装载期必须"宁拒勿猜"：一个拼错的类别名如果被静默兜底成 {@code NORMAL}，
     * 首轮结果就会出现"看似全绿、实则分桶失真"的假绿。</p>
     */
    public static EvalCategory of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_CATEGORY_ABSENT: 类别不可为空");
        }
        String key = raw.trim().toUpperCase(java.util.Locale.ROOT);
        for (EvalCategory c : values()) {
            if (c.name().equals(key)) {
                return c;
            }
        }
        throw new IllegalArgumentException("WF_EVAL_CATEGORY_UNKNOWN: 未知评测类别=" + raw
                + "（在册 6 值=" + names() + "）");
    }

    /** 在册枚名串（只用于异常文案与证据件）。 */
    public static String names() {
        return String.join("/", ordered().stream().map(Enum::name).toList());
    }

    /** 自证：声明序连续且枚数与 {@link #WIDTH} 一致（装载首步调用）。 */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("WF_EVAL_CATEGORY_DRIFT: 类别枚数=" + values().length
                    + "，应为 " + WIDTH);
        }
        int index = 0;
        for (EvalCategory c : values()) {
            index++;
            if (c.seq != index) {
                throw new IllegalStateException("WF_EVAL_CATEGORY_SEQ: " + c + " 声明序=" + c.seq
                        + "，应为 " + index);
            }
        }
    }
}
