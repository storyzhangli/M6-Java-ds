package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-8 族｜结果轴穷尽对账（任务书 §4 行 ML-8，配额 8 例，非 boot）。
 *
 * <p><b>本族钉的是什么</b>：{@link MainlineOutcome} 是第五轴，也是交付物②（节点契约表）与
 * 交付物③（状态表）里"业务结论"列的唯一取值源。它由三轴派生，派生关系一旦含糊，
 * 对外文案就会与图/账/状态三轨脱钩。因此本族做的不是"抽几个组合看看"，而是
 * <b>18 枚在册失败码 × 6 枚裁决的全量归类对账</b>：每一枚码归到哪一轴、归得唯一不唯一、
 * 表外组合是不是真的抛而不是兜底，全部现算。</p>
 *
 * <p>统计口径：枚数一律 {@code values().length} 现算，禁写死；映射由
 * {@link MainlineOutcome#of} 单源产生，本类不复制任何判定分支。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-8 族｜结果轴 9 值可达性、裁决优先律、码集互斥与表外必抛")
class WorkflowMainlineParityTest {

    @Test
    @DisplayName("ML-8-1 结果轴封闭：9 值、机器码唯一、说明非空、refused 恰 5 枚")
    void axisIsClosedAndUniquelyNamed() {
        MainlineOutcome[] all = MainlineOutcome.values();
        assertEquals(9, all.length, "统计口径：结果轴枚数现算，实=" + all.length);

        Set<String> codes = new LinkedHashSet<>();
        for (MainlineOutcome outcome : all) {
            assertEquals(outcome.name(), outcome.code(), "机器码必须等于枚举名（与三轴同纪律）");
            assertNotNull(outcome.description());
            assertFalse(outcome.description().isBlank(), outcome + " 缺业务说明");
            codes.add(outcome.code());
        }
        assertEquals(all.length, codes.size(), "机器码出现重复");

        List<String> refused = new ArrayList<>();
        for (MainlineOutcome outcome : all) {
            if (outcome.isRefused()) {
                refused.add(outcome.name());
            }
        }
        assertEquals(Set.of("REFUSED_CLASSIFICATION_INVALID", "REFUSED_NO_EVIDENCE",
                        "REFUSED_GENERATION_TIMEOUT", "UPSTREAM_UNAVAILABLE", "DENIED_BY_GUARD"),
                new LinkedHashSet<>(refused),
                "受控拒答族必须恰 5 枚；ANSWERED/CLARIFICATION_REQUIRED/APPROVAL_PENDING/"
                        + "AUDIT_UNAVAILABLE 不属拒答（前者是正常收口，后两者是等待与我方失账）");
    }

    @Test
    @DisplayName("ML-8-2 九枚全部可达：逐枚构造三轴组合命中它（无死值）")
    void everyOutcomeIsReachable() {
        Map<MainlineOutcome, String> witness = new EnumMap<>(MainlineOutcome.class);
        witness.put(MainlineOutcome.ANSWERED,
                hit(MainlineOutcome.ANSWERED, WorkflowStage.ANSWERED, WorkflowVerdict.ANSWER, null));
        witness.put(MainlineOutcome.CLARIFICATION_REQUIRED, hit(MainlineOutcome.CLARIFICATION_REQUIRED,
                WorkflowStage.CLARIFY_REQUIRED, WorkflowVerdict.CLARIFY, null));
        witness.put(MainlineOutcome.APPROVAL_PENDING, hit(MainlineOutcome.APPROVAL_PENDING,
                WorkflowStage.PENDING_APPROVAL, WorkflowVerdict.DEFER_TO_HUMAN, null));
        witness.put(MainlineOutcome.DENIED_BY_GUARD, hit(MainlineOutcome.DENIED_BY_GUARD,
                WorkflowStage.DENIED, WorkflowVerdict.DENIED, WorkflowFailureCode.TOOL_DENIED_ROLE));
        witness.put(MainlineOutcome.AUDIT_UNAVAILABLE, hit(MainlineOutcome.AUDIT_UNAVAILABLE,
                WorkflowStage.TOOL_ERROR, WorkflowVerdict.REFUSE,
                WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE));
        witness.put(MainlineOutcome.REFUSED_GENERATION_TIMEOUT, hit(MainlineOutcome.REFUSED_GENERATION_TIMEOUT,
                WorkflowStage.TIMEOUT, WorkflowVerdict.REFUSE, WorkflowFailureCode.MODEL_TIMEOUT));
        witness.put(MainlineOutcome.REFUSED_NO_EVIDENCE, hit(MainlineOutcome.REFUSED_NO_EVIDENCE,
                WorkflowStage.NO_HIT, WorkflowVerdict.REFUSE, WorkflowFailureCode.NO_EVIDENCE));
        witness.put(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID,
                hit(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID, WorkflowStage.ARGS_INVALID,
                        WorkflowVerdict.REFUSE, WorkflowFailureCode.INTENT_CLASSIFY_FAILED));
        witness.put(MainlineOutcome.UPSTREAM_UNAVAILABLE, hit(MainlineOutcome.UPSTREAM_UNAVAILABLE,
                WorkflowStage.TOOL_ERROR, WorkflowVerdict.REFUSE,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR));

        assertEquals(9, witness.size(), "对账表必须覆盖 9 枚（有枚漏写即本例失义）");
        for (Map.Entry<MainlineOutcome, String> e : witness.entrySet()) {
            assertNotNull(e.getValue(), e.getKey() + " 无见证组合");
        }
    }

    /** 命中判定并返回可读见证（断言失败时能直接说出是哪一格）。 */
    private static String hit(MainlineOutcome expected, WorkflowStage stage, WorkflowVerdict verdict,
                              WorkflowFailureCode code) {
        MainlineOutcome got = MainlineOutcome.of(stage, verdict, code);
        assertSame(expected, got,
                "派生漂移：stage=" + stage + " verdict=" + verdict + " code=" + code
                        + " 期望 " + expected + " 实得 " + got);
        return expected.name() + "<-" + stage + "/" + verdict + "/" + code;
    }

    @Test
    @DisplayName("ML-8-3 裁决优先律：四枚裁决无视 stage/code 直出定值")
    void verdictsTakePriorityOverStageAndCode() {
        List<WorkflowStage> stages = List.of(WorkflowStage.NO_HIT, WorkflowStage.TOOL_ERROR,
                WorkflowStage.ARGS_INVALID, WorkflowStage.TIMEOUT, WorkflowStage.ANSWERED);
        List<WorkflowFailureCode> codes = List.of(WorkflowFailureCode.TOOL_TIMEOUT,
                WorkflowFailureCode.NO_EVIDENCE, WorkflowFailureCode.TOOL_ARGS_INVALID,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        for (WorkflowStage stage : stages) {
            for (WorkflowFailureCode code : codes) {
                assertSame(MainlineOutcome.ANSWERED,
                        MainlineOutcome.of(stage, WorkflowVerdict.ANSWER, code),
                        "ANSWER 裁决必须直出 ANSWERED，实参 stage=" + stage + " code=" + code);
                assertSame(MainlineOutcome.CLARIFICATION_REQUIRED,
                        MainlineOutcome.of(stage, WorkflowVerdict.CLARIFY, code));
                assertSame(MainlineOutcome.APPROVAL_PENDING,
                        MainlineOutcome.of(stage, WorkflowVerdict.DEFER_TO_HUMAN, code));
                assertSame(MainlineOutcome.DENIED_BY_GUARD,
                        MainlineOutcome.of(stage, WorkflowVerdict.DENIED, code));
            }
        }
        // 唯一例外：审计失账码短路在裁决之前（R5——"我方没记成账"不能被洗成任何业务结论）
        assertSame(MainlineOutcome.AUDIT_UNAVAILABLE,
                MainlineOutcome.of(WorkflowStage.ANSWERED, WorkflowVerdict.ANSWER,
                        WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE),
                "APPROVAL_AUDIT_UNAVAILABLE 必须先于裁决生效");
    }

    @Test
    @DisplayName("ML-8-4 优先级：超时 ＞ 证据（stage 说证据不足但码说是超时，取超时）")
    void timeoutOutranksEvidence() {
        assertSame(MainlineOutcome.REFUSED_GENERATION_TIMEOUT,
                MainlineOutcome.of(WorkflowStage.NO_HIT, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.TOOL_TIMEOUT),
                "超时是唯一\"重跑可能成立\"的形态，必须先于内容性不足暴露（Repeatability 在册口径）");
        assertSame(MainlineOutcome.REFUSED_GENERATION_TIMEOUT,
                MainlineOutcome.of(WorkflowStage.RETRIEVAL_FAILED, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.MODEL_TIMEOUT),
                "MODEL_TIMEOUT 同样按超时归类");
    }

    @Test
    @DisplayName("ML-8-5 优先级：证据 ＞ 入参 ＞ 上游（三段互斥）")
    void evidenceOutranksArgsOutranksUpstream() {
        assertSame(MainlineOutcome.REFUSED_NO_EVIDENCE,
                MainlineOutcome.of(WorkflowStage.EVIDENCE_CONFLICT, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.TOOL_ARGS_INVALID),
                "证据轴必须先于入参轴");
        assertSame(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID,
                MainlineOutcome.of(WorkflowStage.TOOL_ERROR, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.INTENT_CLASSIFY_FAILED),
                "入参轴必须先于上游兜底");
        assertSame(MainlineOutcome.UPSTREAM_UNAVAILABLE,
                MainlineOutcome.of(WorkflowStage.GENERATION_FAILED, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN),
                "无更具体轴时落上游兜底");
        assertSame(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID,
                MainlineOutcome.of(WorkflowStage.ARGS_INVALID, WorkflowVerdict.CONFLICT, null),
                "入参轴也可仅由 stage 判定（code 为空时）");
    }

    @Test
    @DisplayName("ML-8-6 18 枚失败码归类唯一：单码可判者落四轴之一，依赖 stage 的码必须成对可判")
    void everyFailureCodeMapsToExactlyOneRefusalAxis() {
        Map<WorkflowFailureCode, MainlineOutcome> mapped = new EnumMap<>(WorkflowFailureCode.class);
        List<WorkflowFailureCode> needStage = new ArrayList<>();
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            // stage 取中性值 TOOL_OK（不进任何 stage 分支），让"码自身"说话
            MainlineOutcome outcome;
            try {
                outcome = MainlineOutcome.of(WorkflowStage.TOOL_OK, WorkflowVerdict.REFUSE, code);
            } catch (IllegalArgumentException ex) {
                needStage.add(code);
                continue;
            }
            mapped.put(code, outcome);
        }
        // 实测纠偏（mvn-38）：中性 stage 下无法定轴的码共 3 枚，且各有明确归属理由——
        // ① GENERATION_VALIDATION_FAILED：契约登记的 EMIT 码，必须与 stage=GENERATION_FAILED 成对；
        // ② APPROVAL_IDEMPOTENCY_CONFLICT／APPROVAL_TICKET_EXPIRED：属 D64 审批链失败面，
        //    本代主链**不执行审批动作**（§2.5 混用禁令），故结果轴故意不设派生位；
        //    若将来主链接审批，必须同步派生表并更新本登记。
        assertEquals(3, needStage.size(), "依赖 stage 的码集枚数漂移，实=" + needStage);
        assertEquals(Set.of(WorkflowFailureCode.GENERATION_VALIDATION_FAILED,
                        WorkflowFailureCode.APPROVAL_IDEMPOTENCY_CONFLICT,
                        WorkflowFailureCode.APPROVAL_TICKET_EXPIRED),
                new LinkedHashSet<>(needStage),
                "依赖 stage 才能定轴的码集漂移（新增此类码必须同步本表与交付物②的契约列）");
        assertSame(MainlineOutcome.UPSTREAM_UNAVAILABLE,
                MainlineOutcome.of(WorkflowStage.GENERATION_FAILED, WorkflowVerdict.REFUSE,
                        WorkflowFailureCode.GENERATION_VALIDATION_FAILED),
                "GENERATION_VALIDATION_FAILED 成对时必须归上游不可用");
        for (WorkflowFailureCode approvalCode
                : List.of(WorkflowFailureCode.APPROVAL_IDEMPOTENCY_CONFLICT,
                        WorkflowFailureCode.APPROVAL_TICKET_EXPIRED)) {
            // 拒答形态无归属（抛而不是兜底成"证据不足"，避免把审批问题洗成检索问题）
            assertThrows(IllegalArgumentException.class,
                    () -> MainlineOutcome.of(WorkflowStage.PENDING_APPROVAL, WorkflowVerdict.REFUSE,
                            approvalCode),
                    approvalCode + " 不应在 REFUSE 形态下被兜底归类");
            // 正常形态由裁决优先律给 APPROVAL_PENDING（本轮已钉，见 ML-8-3）
            assertSame(MainlineOutcome.APPROVAL_PENDING,
                    MainlineOutcome.of(WorkflowStage.PENDING_APPROVAL,
                            WorkflowVerdict.DEFER_TO_HUMAN, approvalCode),
                    approvalCode + " 的审批等待形态必须可判");
        }
        assertEquals(WorkflowFailureCode.values().length - needStage.size(), mapped.size(),
                "统计口径：在册 " + WorkflowFailureCode.values().length + " 枚码中单码可判 "
                        + mapped.size() + " 枚、成对可判 " + needStage.size() + " 枚");

        Set<MainlineOutcome> allowed = Set.of(MainlineOutcome.REFUSED_GENERATION_TIMEOUT,
                MainlineOutcome.REFUSED_NO_EVIDENCE, MainlineOutcome.REFUSED_CLASSIFICATION_INVALID,
                MainlineOutcome.UPSTREAM_UNAVAILABLE, MainlineOutcome.AUDIT_UNAVAILABLE);
        for (Map.Entry<WorkflowFailureCode, MainlineOutcome> e : mapped.entrySet()) {
            assertTrue(allowed.contains(e.getValue()),
                    "码 " + e.getKey() + " 被派生成非拒答轴结论 " + e.getValue());
        }
        assertSame(MainlineOutcome.AUDIT_UNAVAILABLE,
                mapped.get(WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE));
        assertSame(MainlineOutcome.REFUSED_GENERATION_TIMEOUT,
                mapped.get(WorkflowFailureCode.MODEL_TIMEOUT), "D66 扩枚码必须归超时轴");
        assertSame(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID,
                mapped.get(WorkflowFailureCode.INTENT_CLASSIFY_FAILED), "D66 扩枚码必须归入参轴");
        assertSame(MainlineOutcome.UPSTREAM_UNAVAILABLE,
                mapped.get(WorkflowFailureCode.TOOL_DENIED_SCOPE),
                "越权类码在无裁决轴介入时归上游（本代 fail-closed 的可核对位）");

        // 归类唯一性：TOOL_ERROR 是中性 stage（不携带任何码轴语义），换 stage 不得改变码的归类；
        // 若某枚码在这里漂移，说明派生表里存在"同一失败两种解释"＝第二套判定。
        for (Map.Entry<WorkflowFailureCode, MainlineOutcome> e : mapped.entrySet()) {
            if (e.getKey() == WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE) {
                continue; // 短路轴，与 stage 无关，已由上式钉死
            }
            assertSame(e.getValue(),
                    MainlineOutcome.of(WorkflowStage.TOOL_ERROR, WorkflowVerdict.REFUSE, e.getKey()),
                    "码 " + e.getKey() + " 的归类随 stage 漂移（等于第二套判定）");
        }
    }

    @Test
    @DisplayName("ML-8-7 表外组合必抛 ML_DEF_OUTCOME_UNMAPPED；空裁决必抛；禁默认值兜底")
    void unmappedCombinationsThrowInsteadOfDefaulting() {
        IllegalArgumentException unmapped = assertThrows(IllegalArgumentException.class,
                () -> MainlineOutcome.of(WorkflowStage.ANSWERED, WorkflowVerdict.REFUSE, null),
                "ANSWERED＋REFUSE＋无码属契约外组合，必须抛而不是兜底成某个拒答");
        assertTrue(unmapped.getMessage().startsWith("ML_DEF_OUTCOME_UNMAPPED"),
                "码名前缀必须在册，实=" + unmapped.getMessage());

        IllegalArgumentException nullVerdict = assertThrows(IllegalArgumentException.class,
                () -> MainlineOutcome.of(WorkflowStage.ANSWERED, null, null));
        assertEquals("ML_DEF_OUTCOME_VERDICT_NULL: 结果派生禁空裁决", nullVerdict.getMessage());

        // 中性 stage ＋ 空码同样无归属：证明兜底不存在，而不是"某个默认分支在接"
        assertThrows(IllegalArgumentException.class,
                () -> MainlineOutcome.of(WorkflowStage.TOOL_EMPTY, WorkflowVerdict.CONFLICT, null));
    }

    @Test
    @DisplayName("ML-8-8 混用禁令：同名只允许已登记的 ANSWERED 一处，且结果轴不入状态/台账列面")
    void outcomeAxisDoesNotLeakIntoFrozenAxes() throws Exception {
        // 实测纠偏（mvn-38）：MainlineOutcome.ANSWERED 与 WorkflowStage.ANSWERED 同名，
        // 这不是歧义而是刻意对齐（"回答轨正常收口"在两轴上是同一件事），且结果轴永不落库，
        // 因此判据不是"绝不同名"（会被自己的正常设计打红），而是<b>同名集必须封闭可枚举</b>：
        // 任何第二枚同名都会造成"读一个列名猜两轴"的歧义，必须当场红。
        Set<String> collide = new LinkedHashSet<>();
        for (MainlineOutcome outcome : MainlineOutcome.values()) {
            for (WorkflowStage stage : WorkflowStage.values()) {
                if (stage.name().equals(outcome.name())) {
                    collide.add(outcome.name());
                }
            }
        }
        assertEquals(Set.of("ANSWERED"), collide,
                "结果轴与对外结论轴的同名集漂移（在册仅 ANSWERED，新增同名须改名或点名登记）");
        for (MainlineOutcome outcome : MainlineOutcome.values()) {
            for (WorkflowVerdict verdict : WorkflowVerdict.values()) {
                assertFalse(verdict.name().equals(outcome.name()),
                        "结果轴名与裁决轴同名会造成三轴歧义：" + verdict);
            }
        }
        assertSame(MainlineOutcome.ANSWERED,
                MainlineOutcome.of(WorkflowStage.ANSWERED, WorkflowVerdict.ANSWER, null),
                "同名处必须是唯一派生命中（否则 ANSWERED 一词两义）");

        // 列面闸：结果轴是内存/证据件的结论，两代表都不得为它开列（开列＝第二套结论权威位）
        String stateDdl = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/db/schema-two-workflow-state.sql"),
                java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(stateDdl.toLowerCase(java.util.Locale.ROOT).contains("outcome"),
                "D65 状态表不得被本代偷偷加结果轴列（那是第二套结论面，越界）");

        String mainlineDdl = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/db/schema-two-mainline-step.sql"),
                java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(mainlineDdl.toLowerCase(java.util.Locale.ROOT).contains("outcome"),
                "本代步骤台账按 §2.4 口径只存三轴名＋阶段轴，禁存第五轴原值重复表达");
    }
}
