package com.zl.d73.workflow.eval;

import com.zl.d73.workflow.eval.EvalReplayRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 业务成功判据（封闭 12 值，本代"业务成功标准"的可执行形态）。
 *
 * <p><b>为什么判据必须是枚举而不是散文</b>：需求要的是"固定预期分支、证据和最终状态"，
 * 并且要能回放。若成功标准写成一句人话（"回答应当切题"），它既不能被装载侧校验，
 * 也不能被回放侧执行——评测集会退化成人读清单。本枚举把每条判据绑定到
 * {@link EvalReplayRunner} 的一个具体断言上：判据名＝断言名，一条都空转不了。</p>
 *
 * <p><b>新增判据的代价是可控的</b>：装载侧用 {@link #of(String)} 严格解析，
 * 未知名直接拒载；回放侧 {@link EvalReplayRunner} 的 {@code switch} 覆盖全部枚值，
 * 漏一值即编译失败（{@code default} 分支显式抛错，防"枚举扩了但断言没写"的静默假绿）。</p>
 *
 * @param seq      声明序（交付物判据表的行序单源）
 * @param label    中文判据（只用于展示）
 * @param core     是否所有样例都必须声明（核心八判据）
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public enum EvalCriterion {

    /** 主名分支与预期一致。 */
    ROUTE_BRANCH("主名分支命中预期", true),

    /** 置信档与预期一致（档位在 {@code RouteConfidence} 的整数边界上现算）。 */
    ROUTE_CONFIDENCE("置信档等于预期", true),

    /** 对外裁决与预期一致（在册 6 值结论轴）。 */
    ROUTE_VERDICT("对外裁决等于预期", true),

    /** 判定依据可解释：{@code rationale} 非空且全部落在在册码集内。 */
    RATIONALE_EXPLAINABLE("判定依据非空且在册", true),

    /** 派发权与分支可执行性、准入结论一致（未授权与不可执行分支一律零派发）。 */
    DISPATCH_AUTHORITY("派发位与授权事实一致", true),

    /** 拒绝必带在册失败码，且码在 {@code RouteGate} 拒绝轴内；非拒绝不得带码。 */
    DENIAL_CODE_ON_AXIS("拒绝码在轴内且与裁决互检", true),

    /** 证据轴：{@code requireHit=true} 时命中数达下限且声明分块全在命中集内。 */
    EVIDENCE_HIT("要求有据时语料确能定位", false),

    /** 证据轴反向：{@code requireHit=false} 时语料确无命中。 */
    EVIDENCE_ABSENT("要求无据时语料确无命中", false),

    /** 预期终态是在册状态机的合法收口点（从 {@code CREATED} 可达）。 */
    FINAL_STATE_REACHABLE("预期终态在册可达", true),

    /** 恢复处置与在册策略现算一致（含处置自带的收口态）。 */
    RECOVERY_DISPOSITION("恢复处置与在册策略一致", false),

    /** 审批依据落 {@code AP_FLOW_} 封闭前缀，且事件轴与放行位自洽。 */
    APPROVAL_REASON_KEPT("审批依据在册且理由位保留", false),

    /** 结论轴与业务终态不矛盾（有恢复／审批轴时以在册策略现算的收口态为权威）。 */
    VERDICT_STATE_COHERENT("裁决与终态不自相矛盾", true);

    /** 判据枚数（结构测试与交付物同源引用）。 */
    public static final int WIDTH = 12;

    private final int seq;
    private final String label;
    private final boolean core;

    EvalCriterion(String label, boolean core) {
        this.seq = ordinal() + 1;
        this.label = label;
        this.core = core;
    }

    public int seq() {
        return seq;
    }

    public String label() {
        return label;
    }

    /** 是否每例必须声明。 */
    public boolean core() {
        return core;
    }

    /** 全部核心判据（装载侧强制每例齐备）。 */
    public static List<EvalCriterion> coreCriteria() {
        return Arrays.stream(values()).filter(EvalCriterion::core).toList();
    }

    /** 声明序快照。 */
    public static List<EvalCriterion> ordered() {
        return List.of(values());
    }

    /** 严格解析（未知名抛错，禁静默兜底）。 */
    public static EvalCriterion of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_CRITERION_ABSENT: 判据名不可为空");
        }
        String key = raw.trim().toUpperCase(java.util.Locale.ROOT);
        for (EvalCriterion c : values()) {
            if (c.name().equals(key)) {
                return c;
            }
        }
        throw new IllegalArgumentException("WF_EVAL_CRITERION_UNKNOWN: 未知判据=" + raw
                + "（在册 " + WIDTH + " 值="
                + String.join("/", ordered().stream().map(Enum::name).toList()) + "）");
    }

    /** 去重与核心完备性自检（装载侧调用，返回缺失的核心判据名）。 */
    public static List<String> missingCore(List<EvalCriterion> declared) {
        Objects.requireNonNull(declared, "declared");
        List<String> missing = new ArrayList<>();
        for (EvalCriterion c : coreCriteria()) {
            if (!declared.contains(c)) {
                missing.add(c.name());
            }
        }
        return List.copyOf(missing);
    }

    /** 自证：枚数与声明序一致（禁本代无意扩枚而不改结构闸）。 */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("WF_EVAL_CRITERION_DRIFT: 判据枚数=" + values().length
                    + "，应为 " + WIDTH);
        }
        int index = 0;
        for (EvalCriterion c : values()) {
            index++;
            if (c.seq != index) {
                throw new IllegalStateException("WF_EVAL_CRITERION_SEQ: " + c + " 声明序=" + c.seq
                        + "，应为 " + index);
            }
        }
    }
}
