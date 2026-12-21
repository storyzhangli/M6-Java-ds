package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.WorkflowDefinition;
import com.zl.d68.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LG 族｜循环护栏与链上界（需求「禁止无限循环」的可计算权威）。
 *
 * <p><b>本类要同时钉两件相反的事</b>：① 上界<b>存在且有限</b>（越限必抛，不是靠预算耗尽
 * 自然收敛）；② 上界的<b>数值来源是在册图</b>（{@code WorkflowDefinition.NODES.size()}），
 * 而不是某个手写的 8 或 16——否则图加一枚节点后「最坏链步数」就成了假事实。</p>
 *
 * <p><b>与 {@code maxSteps} 的关系必须外显</b>：{@code MainlineConfig.maxSteps}（在册默认 10）
 * 在本仓<b>不</b>限制链步数——引擎取的是节点数（任务书 §1.6 G3 实测）。
 * 本类以 {@code LG-07}/{@code LG-08} 两条断言把这条差异钉成事实，
 * 使「改 maxSteps 期望改变链长」这类误读在测试面上直接失败。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("LG 族｜LoopGuard 链上界、上限闸与标识形态")
class LoopGuardTest {

    private static final int NODES = WorkflowDefinition.NODES.size();

    @Test
    @DisplayName("LG-01 节点数现取自在册图（非字面量），且与图闭合断言共存")
    void nodeCountComesFromGraph() {
        assertEquals(NODES, LoopGuard.nodeCount());
        assertEquals(NODES, LoopGuard.engineStepCap(),
                "引擎实际步上限权威＝节点数，本代零改动（DEC-03 甲）");
        WorkflowDefinition.assertClosed();
    }

    @Test
    @DisplayName("LG-02 重驱上限在册 1，可配置域 [0,2]（0＝完全禁用重驱）")
    void capRangeIsClosed() {
        assertEquals(1, LoopGuard.CHAIN_REDRIVE_CAP);
        assertEquals(0, LoopGuard.CHAIN_REDRIVE_CAP_MIN);
        assertEquals(2, LoopGuard.CHAIN_REDRIVE_CAP_MAX);
        LoopGuard.validateCap(0);
        LoopGuard.validateCap(1);
        LoopGuard.validateCap(2);
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.validateCap(-1));
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.validateCap(3));
    }

    @Test
    @DisplayName("LG-03 最坏链步数＝节点数×（上限＋1），逐值现算")
    void chainStepUpperBoundIsDerived() {
        assertEquals(NODES, LoopGuard.chainStepUpperBound(0), "R=0 时链即单次 run");
        assertEquals(NODES * 2, LoopGuard.chainStepUpperBound(1));
        assertEquals(NODES * 3, LoopGuard.chainStepUpperBound(2));
        assertTrue(LoopGuard.chainStepUpperBound(LoopGuard.CHAIN_REDRIVE_CAP_MAX)
                        <= LoopGuard.CHAIN_STEP_CEILING_HARD_LIMIT,
                "可配置域内的最坏链步数必须落在天花板内");
    }

    @Test
    @DisplayName("LG-04 链墙钟预算由单 run 预算乘算得到（禁第二份预算字面量）")
    void chainDeadlineIsMultipleOfRunDeadline() {
        assertEquals(8000L, LoopGuard.chainDeadlineMillis(8000L, 0));
        assertEquals(16000L, LoopGuard.chainDeadlineMillis(8000L, 1));
        assertEquals(24000L, LoopGuard.chainDeadlineMillis(8000L, 2));
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.chainDeadlineMillis(0L, 1),
                "单 run 预算非正即拒——0 预算会让链预算也成 0，等价于禁用整条链");
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.chainDeadlineMillis(1000L, 9));
    }

    @Test
    @DisplayName("LG-05 assertWithinCap：允许 1..R+1，越限抛 WF_LOOP_GUARD_TRIP")
    void attemptCeilingTripsExactlyPastTheLimit() {
        LoopGuard.assertWithinCap(1, 1);
        LoopGuard.assertWithinCap(2, 1);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> LoopGuard.assertWithinCap(3, 1));
        assertTrue(ex.getMessage().startsWith("WF_LOOP_GUARD_TRIP"), "实=" + ex.getMessage());
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.assertWithinCap(0, 1),
                "attemptNo<1 不是合法尝试号");
        // R=0 臂：完全禁用重驱时，第二次即抛
        assertThrows(IllegalStateException.class, () -> LoopGuard.assertWithinCap(2, 0));
    }

    @Test
    @DisplayName("LG-06 入账闸判据闭合：assertWithinCap ⟺ runCountExceeded，并与 redriveExhausted 差一格")
    void exhaustedPredicateAgreesWithAssertion() {
        for (int cap = LoopGuard.CHAIN_REDRIVE_CAP_MIN; cap <= LoopGuard.CHAIN_REDRIVE_CAP_MAX; cap++) {
            for (int attempt = LoopGuard.FIRST_ATTEMPT; attempt <= cap + 3; attempt++) {
                boolean permitted;
                try {
                    LoopGuard.assertWithinCap(attempt, cap);
                    permitted = true;
                } catch (IllegalStateException ex) {
                    permitted = false;
                }
                assertEquals(permitted, !LoopGuard.runCountExceeded(attempt, cap),
                        "统计口径：cap=" + cap + " attempt=" + attempt
                                + " 的拦截布尔（拦截点与入账判据必须同轴，否则台账与守卫各说各话）");
                // 刻意保留的一格差异：最后一次合法 run 上「跑完之后已无余量」为真，
                // 但「这一次本身越限」为假——入账闸必须用后者，用前者会系统性漏记事故前的最后一行。
                assertEquals(LoopGuard.redriveExhausted(attempt, cap),
                        LoopGuard.runCountExceeded(attempt + 1, cap),
                        "cap=" + cap + " attempt=" + attempt + " 两轴应错开恰一格");
            }
        }
        assertFalse(LoopGuard.runCountExceeded(2, 1), "cap=1 的第 2 次 run 合法，必须能入账");
        assertTrue(LoopGuard.redriveExhausted(2, 1), "第 2 次跑完后不得再重驱");
        assertTrue(LoopGuard.runCountExceeded(3, 1), "第 3 次 run 越限");
    }

    @Test
    @DisplayName("LG-07 maxSteps 是假旋钮：链上界不随其变化（在册事实外显，禁误读）")
    void maxStepsDoesNotDriveChainBound() {
        com.zl.d68.workflow.mainline.MainlineConfig config =
                new com.zl.d68.workflow.mainline.MainlineConfig();
        config.validate();
        int defaultMaxSteps = config.getMaxSteps();
        config.setMaxSteps(64);
        config.validate();
        assertEquals(NODES * (LoopGuard.CHAIN_REDRIVE_CAP + 1),
                LoopGuard.chainStepUpperBound(LoopGuard.CHAIN_REDRIVE_CAP),
                "链上界只由图与重驱上限决定——maxSteps 从 " + defaultMaxSteps + " 调到 64 不改链上界");
        assertTrue(defaultMaxSteps >= NODES,
                "装配期下界自检要求 maxSteps>=节点数，否则 WorkflowMainline 会抛 ML_DEF_CONFIG_STEPS");
    }

    @Test
    @DisplayName("LG-08 引擎步上限取自图，与 maxSteps 数值可以不等（G3 的直接证据）")
    void engineCapIsGraphNotConfig() {
        assertEquals(NODES, LoopGuard.engineStepCap());
        int configured = new com.zl.d68.workflow.mainline.MainlineConfig().getMaxSteps();
        assertFalse(configured == NODES && configured == LoopGuard.chainStepUpperBound(1),
                "三者若全等，本判据就失去区分力（现测 maxSteps=" + configured + "，图=" + NODES + "）");
    }

    @Test
    @DisplayName("LG-09 链标识形态 WFC-＋32 位小写十六进制，生成值唯一且过闸")
    void chainIdFormIsEnforced() {
        Set<String> seen = new HashSet<>();
        List<String> generated = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            String id = LoopGuard.newChainId();
            LoopGuard.requireChainIdForm(id);
            assertEquals(36, id.length());
            assertTrue(id.startsWith(LoopGuard.CHAIN_ID_PREFIX));
            assertTrue(LoopGuard.CHAIN_ID_PATTERN.matcher(id).matches(), id);
            generated.add(id);
            seen.add(id);
        }
        assertEquals(generated.size(), seen.size(), "200 枚生成值不得重复");
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.requireChainIdForm(null));
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.requireChainIdForm(""));
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.requireChainIdForm("WFS-"
                + "0123456789abcdef0123456789abcdef"), "runId 形态不得冒充链标识");
        assertThrows(IllegalArgumentException.class, () -> LoopGuard.requireChainIdForm("WFC-"
                + "0123456789ABCDEF0123456789ABCDEF"), "大写十六进制按在册形态拒收");
    }

    @Test
    @DisplayName("LG-10 pathOf 只出节点名，零业务文本")
    void pathProjectionIsNamesOnly() {
        assertEquals("AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE",
                LoopGuard.pathOf(RecoveryTestFixtures.PATH_TO_RETRIEVE));
        assertEquals("", LoopGuard.pathOf(List.of()));
        List<WorkflowNode> withNull = new ArrayList<>();
        withNull.add(WorkflowNode.AUTHZ);
        withNull.add(null);
        assertEquals("AUTHZ>?", LoopGuard.pathOf(withNull));
    }

    @Test
    @DisplayName("LG-11 纯函数件形制：final 类、私有构造、构造即抛（禁被装配成协调器）")
    void guardIsPureFunctionShape() throws Exception {
        assertTrue(Modifier.isFinal(LoopGuard.class.getModifiers()));
        Constructor<LoopGuard> ctor = LoopGuard.class.getDeclaredConstructor();
        assertTrue(Modifier.isPrivate(ctor.getModifiers()));
        ctor.setAccessible(true);
        // 反射调用会把构造内抛出的异常包成 InvocationTargetException，判据要看 cause，不能看外层类型
        java.lang.reflect.InvocationTargetException wrapped = assertThrows(
                java.lang.reflect.InvocationTargetException.class, ctor::newInstance);
        assertTrue(wrapped.getCause() instanceof AssertionError,
                "私有构造必须自证不可实例化（纯函数面形制），实因=" + wrapped.getCause());
    }
}
