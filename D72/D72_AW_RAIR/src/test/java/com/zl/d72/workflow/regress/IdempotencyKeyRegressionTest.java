package com.zl.d72.workflow.regress;

import com.zl.d72.tool.adapter.SessionDerivedTicketAdapter;
import com.zl.d72.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d72.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d72.workflow.failure.LoopGuard;
import com.zl.d72.workflow.resume.ResumeTaskPolicy;
import com.zl.d72.workflow.route.RouteDecisionJournal;
import com.zl.d72.workflow.state.WorkflowStateEventPolicy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IK 族｜幂等键轴册对账（交付物②的键面）。
 *
 * <p><b>本族要证的两件事</b>：① 册里登记的<b>前缀与形态串确来自在册常量</b>
 * （逐枚与 {@code WorkflowStateEventPolicy.EVENT_PREFIX} 等在册字面比等值，
 * 而不是与本包自抄的串比——那样只会自证自）；② <b>同输入两次构造同值</b>，
 * 且随机号段轴的两次构造<b>必不同值</b>（否则说明该轴被误登记为稳定轴，
 * 重启等价会在这里假绿）。两件事合起来才是「幂等回归」的键面结论。</p>
 */
@DisplayName("IK 族｜幂等键轴册对账")
class IdempotencyKeyRegressionTest {

    /** AC-2：册行数＝轴枚数＝main 现扫的八枚前缀数。 */
    @Test
    @DisplayName("IK-1 键轴册覆盖八枚轴且在册序")
    void ledgerCoversAllAxes() {
        assertEquals(IdempotencyKeyAxis.KeyAxis.WIDTH, IdempotencyKeyLedger.size(),
                "统计口径：册行数 vs 轴枚举枚数（AC-2 现扫八枚）");
        assertEquals(List.of("WS-", "WFS-", "DR-", "AP-", "ART-", "WFC-", "RTD-", "CAND-"),
                IdempotencyKeyLedger.prefixesInOrder(), "在册序前缀清单（现读常量）");
    }

    /** 逐枚与在册常量比等值——本包不拥有这些字面量的真相。 */
    @Test
    @DisplayName("IK-2 前缀与在册常量逐枚同值")
    void prefixesEqualInRegisterConstants() {
        Map<IdempotencyKeyAxis.KeyAxis, String> registered = Map.of(
                IdempotencyKeyAxis.KeyAxis.STATE_EVENT, WorkflowStateEventPolicy.EVENT_PREFIX,
                IdempotencyKeyAxis.KeyAxis.TICKET_DRAFT, TicketDraftIdempotencyPolicy.KEY_PREFIX,
                IdempotencyKeyAxis.KeyAxis.TICKET_APPROVAL, TicketApprovalIdempotencyPolicy.APPROVAL_PREFIX,
                IdempotencyKeyAxis.KeyAxis.RESUME_TASK, ResumeTaskPolicy.TASK_PREFIX,
                IdempotencyKeyAxis.KeyAxis.CHAIN_ATTEMPT, LoopGuard.CHAIN_ID_PREFIX,
                IdempotencyKeyAxis.KeyAxis.ROUTE_DECISION, RouteDecisionJournal.DECISION_ID_PREFIX,
                IdempotencyKeyAxis.KeyAxis.CANDIDATE_REF, SessionDerivedTicketAdapter.REF_PREFIX);
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<IdempotencyKeyAxis.KeyAxis, String> e : registered.entrySet()) {
            String mine = IdempotencyKeyLedger.of(e.getKey()).prefix();
            if (!mine.equals(e.getValue())) {
                wrong.add(e.getKey() + ":册=" + mine + " 在册=" + e.getValue());
            }
        }
        assertEquals(List.of(), wrong, "册内前缀必须逐字等于在册常量（RUN 轴无常量名故不在本判据内）");
        // RUN 轴单独对：在册工厂产出的串必须以册内登记前缀开头
        String run = IdempotencyKeyLedger.randomSample(
                IdempotencyKeyLedger.of(IdempotencyKeyAxis.KeyAxis.RUN));
        assertTrue(run.startsWith(IdempotencyKeyLedger.of(IdempotencyKeyAxis.KeyAxis.RUN).prefix()),
                "RUN 轴样本须以册内前缀开头，实=" + run);
    }

    /** 稳定样本逐枚合本行形态（形态串现读在册 Pattern 或由在册常量派生）。 */
    @Test
    @DisplayName("IK-3 稳定样本全部合形态且逐字可复现")
    void stableSamplesAreFormValidAndReproducible() {
        Map<IdempotencyKeyAxis.KeyAxis, String> first = IdempotencyKeyLedger.stableSamples();
        Map<IdempotencyKeyAxis.KeyAxis, String> second = IdempotencyKeyLedger.stableSamples();
        assertEquals(first, second, "同输入两次构造必须同值（重启等价的键面证据）");
        List<String> bad = new ArrayList<>();
        for (Map.Entry<IdempotencyKeyAxis.KeyAxis, String> e : first.entrySet()) {
            IdempotencyKeyAxis axis = IdempotencyKeyLedger.of(e.getKey());
            if (!axis.stablySampled()) {
                bad.add(e.getKey() + ":被标随机却给出稳定样本");
            }
            if (!axis.matches(e.getValue())) {
                bad.add(e.getKey() + ":不合形态 " + e.getValue());
            }
            if (axis.columnLimit() > 0 && e.getValue().length() > axis.columnLimit()) {
                bad.add(e.getKey() + ":超列宽 " + e.getValue().length() + ">" + axis.columnLimit());
            }
        }
        assertEquals(List.of(), bad, "稳定样本轴逐枚核形态与列宽");
        assertEquals(5, first.size(), "统计口径：可逐字复现的样本轴枚数（另三枚为随机号段轴）");
    }

    /** 随机号段轴：同调用点两次取值必须不同，且仍合形态（防把随机轴误登记为稳定轴）。 */
    @Test
    @DisplayName("IK-4 随机号段轴两次取值不同值但合形态")
    void randomAxesDifferButConform() {
        List<String> wrong = new ArrayList<>();
        for (IdempotencyKeyAxis a : IdempotencyKeyLedger.axes()) {
            if (a.stablySampled()) {
                continue;
            }
            String one = IdempotencyKeyLedger.randomSample(a);
            String two = IdempotencyKeyLedger.randomSample(a);
            if (!a.matches(one) || !a.matches(two)) {
                wrong.add(a.axis() + ":样本不合形态");
            }
            if (one.equals(two)) {
                wrong.add(a.axis() + ":两次随机同值（号段被复用）");
            }
            if (a.determinism() != IdempotencyKeyAxis.Determinism.NONCE_RANDOM) {
                wrong.add(a.axis() + ":非稳定轴却未登记 NONCE_RANDOM");
            }
        }
        assertEquals(List.of(), wrong, "随机号段轴的三条判据");
    }

    /** 跨轴互斥：前缀互不为前缀，样本键两两不同值。 */
    @Test
    @DisplayName("IK-5 跨轴前缀互斥且样本无碰撞")
    void axesAreMutuallyExclusive() {
        List<String> prefixes = IdempotencyKeyLedger.prefixesInOrder();
        Set<String> distinct = new HashSet<>(prefixes);
        assertEquals(prefixes.size(), distinct.size(), "前缀须两两不同值");
        List<String> collide = new ArrayList<>();
        for (int i = 0; i < prefixes.size(); i++) {
            for (int j = i + 1; j < prefixes.size(); j++) {
                String x = prefixes.get(i);
                String y = prefixes.get(j);
                if (x.startsWith(y) || y.startsWith(x)) {
                    collide.add(x + "↔" + y);
                }
            }
        }
        assertEquals(List.of(), collide, "前缀互为前缀会让「按键前缀判族」这条在册判据失义");
        Set<String> samples = new HashSet<>(IdempotencyKeyLedger.stableSamples().values());
        assertEquals(IdempotencyKeyLedger.stableSamples().size(), samples.size(),
                "统计口径：稳定样本去重后枚数（碰撞即跨轴同值）");
    }

    /** 构造点必须真存在（ClassName#method 在在册类上反射定位）。 */
    @Test
    @DisplayName("IK-6 键构造点在册类上可定位")
    void constructorsResolve() {
        List<String> lost = new ArrayList<>();
        for (IdempotencyKeyAxis a : IdempotencyKeyLedger.axes()) {
            String c = a.constructor();
            int hash = c.indexOf('#');
            if (hash <= 0) {
                lost.add(a.axis() + ":形制非法:" + c);
                continue;
            }
            String simple = c.substring(0, hash);
            String method = c.substring(hash + 1);
            Class<?> type = null;
            try {
                type = Class.forName("com.zl.d72." + simple);
            } catch (ClassNotFoundException ignored) {
                // 在册登记用的是短名（如 WorkflowStateEventPolicy），包位由本代逐枚显式给
            }
            if (type == null) {
                type = locateBySimpleName(simple);
            }
            if (type == null) {
                lost.add(a.axis() + ":类未定位 " + simple);
                continue;
            }
            boolean found = false;
            for (java.lang.reflect.Method m : type.getDeclaredMethods()) {
                found |= m.getName().equals(method);
            }
            if (!found) {
                lost.add(a.axis() + ":" + type.getSimpleName() + " 无方法 " + method);
            }
        }
        assertEquals(List.of(), lost, "键构造点锚失配");
    }

    /** 库面兜底轴与非空兜底同值对账。 */
    @Test
    @DisplayName("IK-7 有库面兜底的轴枚数与库面名集合同值")
    void dbFallbackCoverage() {
        int withUk = 0;
        for (IdempotencyKeyAxis a : IdempotencyKeyLedger.axes()) {
            if (!a.dbUk().isEmpty()) {
                withUk++;
            }
        }
        assertEquals(IdempotencyKeyLedger.dbUkNames().size(), withUk,
                "统计口径：登记库面兜底的轴枚数 vs 去重后 uk 名枚数");
        assertTrue(withUk >= 5, "本代现算：至少五枚键轴有 uk 兜底，实=" + withUk);
        assertFalse(IdempotencyKeyLedger.markdownRows().isEmpty(), "表格行须现算非空");
        assertEquals(IdempotencyKeyLedger.size(), IdempotencyKeyLedger.markdownRows().size(),
                "统计口径：表格行数 vs 轴行数");
    }

    /** 两次 machineCodes 调用同值（证据件与测试共用单一渲染源）。 */
    @Test
    @DisplayName("IK-8 机读码串两次装配逐元素同值")
    void machineCodesStable() {
        assertEquals(IdempotencyKeyLedger.machineCodes(), IdempotencyKeyLedger.machineCodes());
        assertSame(IdempotencyKeyLedger.machineCodes().getClass(),
                IdempotencyKeyLedger.machineCodes().getClass(), "返回类型须稳定（禁不同 List 实现来回换）");
        for (String code : IdempotencyKeyLedger.machineCodes()) {
            assertTrue(code.contains("|"), "机读码须为竖线拼接形制，实=" + code);
        }
    }

    /** 按短名在已知包位中定位在册类（在册登记串为短名，本代不猜包名，逐个试到位即止）。 */
    private static Class<?> locateBySimpleName(String simple) {
        for (String pkg : List.of("workflow.state", "workflow.mainline", "workflow.route",
                "workflow.failure", "workflow.resume", "tool.draft", "tool.adapter")) {
            try {
                return Class.forName("com.zl.d72." + pkg + "." + simple);
            } catch (ClassNotFoundException ignored) {
                // 继续试下一个包位；全部落空由调用方记为锚失配
            }
        }
        return null;
    }
}
