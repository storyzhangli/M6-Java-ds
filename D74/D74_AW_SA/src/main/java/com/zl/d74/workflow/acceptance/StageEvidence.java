package com.zl.d74.workflow.acceptance;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 单步验收证据（不可变记录；验收报告的最小可核对单元）。
 *
 * <p><b>观测白名单纪律（R6 同源）</b>：{@link #observations()} 只收
 * 机器码／计数／标识（如 {@code toolStatus=OK}、{@code draftRows=1}、
 * {@code draftId=DR-…}），<b>禁收用户原文、prompt、comment 正文、异常堆栈</b>。
 * 需要留语义时收在册枚举名或码值——这与主链台账只记 {@code input_chars}
 * 长度事实是同一承诺（{@code MainlineRequest} 类注释），演示脚本与证据件
 * 直接序列化本记录，白名单即泄漏面。</p>
 *
 * @param stage       演示阶段（非空）
 * @param verdict     该步四态（非空）
 * @param authority   裁决真件名（取 {@link DemoStage#authority()} 首枚，非空）
 * @param observations 观测白名单（构造期防御性不可变拷贝；键值均为短字符串）
 * @param failureCode 失败/拦截码（在册枚举 name；无失败为 {@code null}）
 * @param elapsedMillis 该步耗时（非负，仅观测位，不参与判据）
 * @author 项目迭代（Workflow 阶段验收）
 */
public record StageEvidence(
        DemoStage stage,
        AcceptanceVerdict verdict,
        String authority,
        Map<String, String> observations,
        String failureCode,
        long elapsedMillis
) {

    public StageEvidence {
        Objects.requireNonNull(stage, "stage 不可为 null");
        Objects.requireNonNull(verdict, "verdict 不可为 null");
        Objects.requireNonNull(authority, "authority 不可为 null");
        observations = Collections.unmodifiableMap(new LinkedHashMap<>(
                Objects.requireNonNull(observations, "observations 不可为 null")));
        if (elapsedMillis < 0) {
            throw new IllegalArgumentException("D74ACC_EVIDENCE_ELAPSED_NEGATIVE");
        }
        if (verdict == AcceptanceVerdict.PASS && failureCode != null) {
            throw new IllegalArgumentException("D74ACC_EVIDENCE_PASS_WITH_CODE: " + stage);
        }
    }

    /** 达成（判据命中），带观测集。 */
    public static StageEvidence pass(DemoStage stage, Map<String, String> observations,
                                     long elapsedMillis) {
        return new StageEvidence(stage, AcceptanceVerdict.PASS,
                stage.authority().get(0), observations, null, elapsedMillis);
    }

    /** 落空（判据不中），失败码必填——无码的 FAIL 不可归因，违反交付纪律。 */
    public static StageEvidence fail(DemoStage stage, Map<String, String> observations,
                                     String failureCode, long elapsedMillis) {
        Objects.requireNonNull(failureCode, "FAIL 必须携带在册失败码: " + stage);
        return new StageEvidence(stage, AcceptanceVerdict.FAIL,
                stage.authority().get(0), observations, failureCode, elapsedMillis);
    }

    /** 前置缺席（依赖步未达成），reason 写进观测位。 */
    public static StageEvidence blocked(DemoStage stage, String reason) {
        return new StageEvidence(stage, AcceptanceVerdict.BLOCKED,
                stage.authority().get(0), Map.of("blockedReason", reason), null, 0L);
    }

    /** 未授权执行（如 boot 闸关），如实留痕。 */
    public static StageEvidence notRun(DemoStage stage, String reason) {
        return new StageEvidence(stage, AcceptanceVerdict.NOT_RUN,
                stage.authority().get(0), Map.of("notRunReason", reason), null, 0L);
    }
}
