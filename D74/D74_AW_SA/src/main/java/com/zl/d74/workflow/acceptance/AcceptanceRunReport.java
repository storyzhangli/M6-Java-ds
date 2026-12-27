package com.zl.d74.workflow.acceptance;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一次场景验收的汇总报告（不可变记录；交付物②演示脚本与证据件的共同载体）。
 *
 * <p><b>整体四态推导规则（单点，禁在消费侧另算）</b>：任一阶段 FAIL→整体 FAIL；
 * 否则任一 BLOCKED／NOT_RUN→整体 BLOCKED；全 PASS→PASS。
 * 整体不是第七种态，仍收口在 {@link AcceptanceVerdict} 四枚之内——
 * 演示话术里的「验收通过」唯一指整体 PASS。</p>
 *
 * <p><b>状态三轴快照（{@link #stateAxes()}，任务书「并核对状态」的落点）</b>：
 * {@code mainlineOutcome}（{@code MainlineOutcome} name）／
 * {@code stateAxisFinal}（{@code WorkflowRunState} name，来自 two_workflow_state 重读）／
 * {@code draftStored}／{@code draftView}（库内态与派生视图<b>同时携带</b>，
 * 对齐 {@code TicketApprovalResult} 的 stored/view 双轴纪律——只回视图态
 * 会让「库里其实还是 PENDING」不可见）／{@code approvalRows}／{@code approvalEffectiveRows}。
 * 全部为字符串/数字观测位，零原文（StageEvidence 同一白名单）。</p>
 *
 * @param scenario     验收场景（非空）
 * @param verdict      整体四态（构造期按推导规则现算，非外部传入）
 * @param runId        主链链路标识（与 two_workflow_state.run_id 同轴）
 * @param tenantId     租户轴（服务端可信身份，非空）
 * @param draftId      草稿标识（未建稿为 {@code null}）
 * @param stages       六步证据（序即 {@link DemoStage#order()} 升序，只读）
 * @param stateAxes    状态三轴快照（只读；键集见类注释）
 * @param totalMillis  全程耗时（非负，观测位）
 * @author 项目迭代（Workflow 阶段验收）
 */
public record AcceptanceRunReport(
        AcceptanceScenario scenario,
        AcceptanceVerdict verdict,
        String runId,
        String tenantId,
        String draftId,
        List<StageEvidence> stages,
        Map<String, String> stateAxes,
        long totalMillis
) {

    public AcceptanceRunReport {
        Objects.requireNonNull(scenario, "scenario 不可为 null");
        Objects.requireNonNull(runId, "runId 不可为 null");
        Objects.requireNonNull(tenantId, "tenantId 不可为 null");
        stages = List.copyOf(Objects.requireNonNull(stages, "stages 不可为 null"));
        stateAxes = Collections.unmodifiableMap(new LinkedHashMap<>(
                Objects.requireNonNull(stateAxes, "stateAxes 不可为 null")));
        if (totalMillis < 0) {
            throw new IllegalArgumentException("D74ACC_REPORT_TOTAL_NEGATIVE");
        }
        // 阶段序=DemoStage 在册序校验（缺步、乱序、重复都拒收）
        int previous = 0;
        for (StageEvidence e : stages) {
            if (e.stage().order() <= previous) {
                throw new IllegalArgumentException("D74ACC_REPORT_STAGES_NOT_ASC: " + e.stage());
            }
            previous = e.stage().order();
        }
        // verdict 由推导规则现算：调用方传入值若与推导不符即拒（防"整体 PASS 但步含 FAIL"）
        AcceptanceVerdict derived = deriveVerdict(stages);
        if (verdict != null && verdict != derived) {
            throw new IllegalArgumentException("D74ACC_REPORT_VERDICT_MISMATCH: 传入="
                    + verdict + " 推导=" + derived);
        }
        verdict = derived;
    }

    /** 构造期推导规则单点。 */
    public static AcceptanceVerdict deriveVerdict(List<StageEvidence> stages) {
        if (stages == null || stages.isEmpty()) {
            return AcceptanceVerdict.NOT_RUN;
        }
        boolean anyBlocked = false;
        for (StageEvidence e : stages) {
            if (e.verdict() == AcceptanceVerdict.FAIL) {
                return AcceptanceVerdict.FAIL;
            }
            if (e.verdict() == AcceptanceVerdict.BLOCKED
                    || e.verdict() == AcceptanceVerdict.NOT_RUN) {
                anyBlocked = true;
            }
        }
        return anyBlocked ? AcceptanceVerdict.BLOCKED : AcceptanceVerdict.PASS;
    }

    /** 便捷构造：verdict 恒按推导规则现算（外部不传）。 */
    public static AcceptanceRunReport of(AcceptanceScenario scenario, String runId,
                                         String tenantId, String draftId,
                                         List<StageEvidence> stages,
                                         Map<String, String> stateAxes, long totalMillis) {
        return new AcceptanceRunReport(scenario, null, runId, tenantId, draftId,
                stages, stateAxes, totalMillis);
    }

    /** 机读行（demo jsonl 载体；键序固定，值零原文）。 */
    public String toMachineRow() {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"scenario\":\"").append(scenario.code())
                .append("\",\"verdict\":\"").append(verdict.code())
                .append("\",\"runId\":\"").append(runId)
                .append("\",\"tenantId\":\"").append(tenantId)
                .append("\",\"draftId\":").append(draftId == null ? "null"
                        : "\"" + draftId + "\"")
                .append(",\"totalMillis\":").append(totalMillis)
                .append(",\"stages\":[");
        for (int i = 0; i < stages.size(); i++) {
            StageEvidence e = stages.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"stage\":\"").append(e.stage().code())
                    .append("\",\"verdict\":\"").append(e.verdict().code())
                    .append("\",\"failureCode\":").append(e.failureCode() == null
                            ? "null" : "\"" + e.failureCode() + "\"")
                    .append(",\"observations\":{");
            boolean first = true;
            for (Map.Entry<String, String> o : e.observations().entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append('"').append(o.getKey()).append("\":\"")
                        .append(escape(o.getValue())).append('"');
            }
            sb.append("}}");
        }
        sb.append("],\"stateAxes\":{");
        boolean first = true;
        for (Map.Entry<String, String> a : stateAxes.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(a.getKey()).append("\":\"")
                    .append(escape(a.getValue())).append('"');
        }
        sb.append("}}");
        return sb.toString();
    }

    private static String escape(String raw) {
        return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
