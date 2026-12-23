package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.mainline.MainlineStepPO;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.run.TwoWorkflowRunPO;
import com.zl.d70.workflow.state.WorkflowRunState;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import com.zl.d70.workflow.state.WorkflowStateMachine;
import com.zl.d70.workflow.state.WorkflowStatePO;
import com.zl.d70.workflow.state.WorkflowStateRecorder;
import com.zl.d70.workflow.state.WorkflowStateRepository;
import com.zl.d70.workflow.state.WorkflowStateTransitions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ER 族｜执行记录聚合与判定（ 代：执行记录与持久化状态）。
 *
 * <p><b>本族证明什么</b>：一条 run 的「实例／步骤态／关联业务 ID／错误摘要」四轴能否被
 * 无副作用地合成一个不可变判定对象，以及六值判定序是否逐格确定。全部为纯内存断言
 * （夹具用 D65 在册的 {@code WorkflowStateMachine.open/apply} 造 PO，禁手拼字段），
 * 因此与库面无关，可在门闭态执行。</p>
 *
 * <p><b>统计口径</b>：本文件用例枚数＝现扫 {@code @Test} 数；判定桶枚数＝
 * {@code ExecutionVerdict.WIDTH}（由 {@code values().length} 现算，非硬编）；
 * 记录轴枚数＝{@code ExecutionRecord.axisCount()}（反射现算）。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@DisplayName("ER 族｜执行记录四轴聚合、六值判定序与负向闸")
class ExecutionRecordTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 23, 9, 0, 0);

    private static final String TENANT = "two-fixture-d70-exec";

    private static final String USER = "u-d70-exec";

    /** 判定序六桶在本族的构造顺序（先匹配先返回，禁并行口径）。 */
    private static final List<ExecutionVerdict> BUCKET_ORDER = List.of(
            ExecutionVerdict.IN_FLIGHT,
            ExecutionVerdict.NODE_AXIS_DRIFT,
            ExecutionVerdict.STALE_UNFINISHED,
            ExecutionVerdict.ASSOCIATION_INCOMPLETE,
            ExecutionVerdict.TERMINAL_CONSISTENT,
            ExecutionVerdict.TERMINAL_WITHOUT_STEPS);

    // ==================== ER-1 结构面 ====================

    @Test
    @DisplayName("ER-1a 记录轴枚数由反射现算，且每轴都有读法（禁哑字段）")
    void everyAxisIsReadable() {
        int fields = 0;
        for (Field f : ExecutionRecord.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
                continue;
            }
            fields++;
            String getter = "get" + Character.toUpperCase(f.getName().charAt(0))
                    + f.getName().substring(1);
            boolean readable = Arrays.stream(ExecutionRecord.class.getMethods())
                    .anyMatch(m -> m.getName().equals(getter)
                            || m.getName().equals(f.getName())
                            || m.getName().equals(f.getName() + "Code")
                            || m.getName().equals("is" + Character.toUpperCase(f.getName().charAt(0))
                                    + f.getName().substring(1)));
            assertTrue(readable, "字段无对应读法：" + f.getName());
        }
        assertEquals(fields, ExecutionRecord.axisCount(),
                "统计口径：实例字段数必须等于 axisCount()（现算自反射）");
        assertTrue(fields >= 20, "四轴合计不得少于 20 枚（实测=" + fields + "）");
    }

    @Test
    @DisplayName("ER-1b 聚合不可变：零 setter，构造器私有，仅 of(...) 一个入口")
    void aggregateIsImmutable() {
        assertEquals(0, Arrays.stream(ExecutionRecord.class.getDeclaredMethods())
                .filter(m -> m.getName().startsWith("set")).count(), "记录件禁 setter（可变即破判定确定性）");
        assertEquals(1, ExecutionRecord.class.getDeclaredConstructors().length,
                "统计口径：构造器枚数（唯一私有构造）");
        assertTrue(Modifier.isPrivate(
                ExecutionRecord.class.getDeclaredConstructors()[0].getModifiers()), "构造必须私有");
        List<String> factories = Arrays.stream(ExecutionRecord.class.getDeclaredMethods())
                .filter(m -> Modifier.isStatic(m.getModifiers()) && "of".equals(m.getName()))
                .map(Method::getName).toList();
        assertEquals(List.of("of"), factories, "统计口径：公开装配入口枚数");
    }

    @Test
    @DisplayName("ER-1c 判定集封闭：枚数现算、code()==name()、可动作集恰一枚")
    void verdictSetIsClosed() {
        assertEquals(ExecutionVerdict.values().length, ExecutionVerdict.WIDTH,
                "统计口径：判定桶枚数必须由 values() 现算");
        assertEquals(BUCKET_ORDER.size(), ExecutionVerdict.WIDTH,
                "本族登记的桶序枚数必须与枚举同值（新增判定必须同时补本族用例）");
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            assertEquals(v.name(), v.code(), "机读码单源纪律：code() 必须等于 name()");
            assertFalse(v.description().isBlank(), "每值必须自带释义：" + v);
        }
        Set<ExecutionVerdict> actionable = new java.util.LinkedHashSet<>();
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            if (v.actionable()) {
                actionable.add(v);
            }
        }
        assertEquals(Set.of(ExecutionVerdict.STALE_UNFINISHED), actionable,
                "统计口径：恢复器可动作集必须恰一枚（DEC-04 甲：只收口陈旧未完成）");
    }

    // ==================== ER-2 判定序逐格 ====================

    @Test
    @DisplayName("ER-2a 在途：非终态＋未陈旧＋关联齐备＋节点对齐 → IN_FLIGHT")
    void inFlightShape() {
        WorkflowStatePO row = openRow(0, WorkflowNode.AUTHZ);
        ExecutionRecord r = ExecutionRecord.of(row, List.of(), null, T0.plusMinutes(1),
                900_000L);
        assertEquals(ExecutionVerdict.IN_FLIGHT, r.verdict());
        assertTrue(r.open());
        assertFalse(r.terminal());
        assertFalse(r.stale());
        assertTrue(r.associationComplete());
        assertEquals(1L, r.getAgeMillis() / 60_000L, "观测时刻晚建行 1 分钟");
    }

    @Test
    @DisplayName("ER-2b 陈旧：阈值内→在途；刚越阈→STALE_UNFINISHED（边界差 1ms）")
    void staleBoundary() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        long stale = 60_000L;
        assertEquals(ExecutionVerdict.IN_FLIGHT,
                ExecutionRecord.of(row, List.of(), null, T0.plusSeconds(60), stale).verdict(),
                "age==阈值（非严格大于）必须判在途，边界不得两头真");
        assertEquals(ExecutionVerdict.STALE_UNFINISHED,
                ExecutionRecord.of(row, List.of(), null, T0.plusSeconds(61), stale).verdict(),
                "age>阈值即陈旧（严格大于）");
    }

    @Test
    @DisplayName("ER-2c 阈值归零＝关闭陈旧判定（DEC-06 甲：未配置即不收口）")
    void zeroThresholdDisablesStale() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        ExecutionRecord r = ExecutionRecord.of(row, List.of(), null, T0.plusYears(3), 0L);
        assertFalse(r.stale(), "staleMillis<=0 时陈旧闸必须恒关");
        assertEquals(ExecutionVerdict.IN_FLIGHT, r.verdict());
        assertTrue(r.getAgeMillis() > 0L, "年龄仍是事实，只是不参与判定");
    }

    @Test
    @DisplayName("ER-2d 漂移优先于陈旧：节点轴不符时先报 NODE_AXIS_DRIFT（DEC-08 甲只报不修）")
    void driftWinsOverStale() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        MainlineStepPO step = step(row.getRunId(), 2, WorkflowNode.CLASSIFY.name());
        ExecutionRecord r = ExecutionRecord.of(row, List.of(step), null,
                T0.plusDays(1), 1L);
        assertTrue(r.stale(), "本例同时满足陈旧条件");
        assertEquals(ExecutionVerdict.NODE_AXIS_DRIFT, r.verdict(),
                "判定序第 3 位必须先于陈旧命中");
        assertTrue(r.driftNotes().stream().anyMatch(n -> n.contains("current_node")),
                "漂移必须给出差异描述，实=" + r.driftNotes());
    }

    @Test
    @DisplayName("ER-2e 关联残缺：会话与工单双空 → ASSOCIATION_INCOMPLETE")
    void associationIncomplete() {
        WorkflowStatePO row = openRow(0, WorkflowNode.AUTHZ);
        row.setSessionId("");
        row.setDraftId("");
        ExecutionRecord r = ExecutionRecord.of(row, List.of(), null, T0.plusMinutes(1), 900_000L);
        assertEquals(ExecutionVerdict.ASSOCIATION_INCOMPLETE, r.verdict());
        assertFalse(r.associationComplete());
    }

    @Test
    @DisplayName("ER-2f 终态优先：终态＋节点漂移仍判终态（不得改写已发生的执行史）")
    void terminalBeatsDrift() {
        WorkflowStatePO row = terminalRow();
        MainlineStepPO step = step(row.getRunId(), 9, WorkflowNode.AUTHZ.name());
        ExecutionRecord r = ExecutionRecord.of(row, List.of(step), null, T0.plusDays(9), 1L);
        assertTrue(r.terminal());
        assertTrue(r.stale(), "陈旧位作为事实仍为真（阈值 1ms＋9 天年龄）");
        assertEquals(ExecutionVerdict.TERMINAL_CONSISTENT, r.verdict(),
                "终态行绝不进入恢复候选集（判定序第 1／2 位先于陈旧命中）");
    }

    @Test
    @DisplayName("ER-2g 账实不符：终态但步序轴零行 → TERMINAL_WITHOUT_STEPS")
    void terminalWithoutSteps() {
        ExecutionRecord r = ExecutionRecord.of(terminalRow(), List.of(), null,
                T0.plusMinutes(1), 900_000L);
        assertEquals(ExecutionVerdict.TERMINAL_WITHOUT_STEPS, r.verdict());
        assertEquals(0, r.getStepCount());
        assertEquals(ExecutionRecord.NO_STEP, r.getLastStepSeq(), "零行时步序取哨兵 0，非 null");
    }

    // ==================== ER-3 末行现算与三轨对账 ====================

    @Test
    @DisplayName("ER-3a 末行＝step_seq 最大值（乱序入参不得影响结论）")
    void lastStepIsMaxSeqNotLastInput() {
        WorkflowStatePO row = openRow(0, WorkflowNode.EMIT);
        List<MainlineStepPO> shuffled = new ArrayList<>(List.of(
                step(row.getRunId(), 3, WorkflowNode.EMIT.name()),
                step(row.getRunId(), 7, WorkflowNode.RISK_GATE.name()),
                step(row.getRunId(), 5, WorkflowNode.RETRIEVE.name())));
        ExecutionRecord r = ExecutionRecord.of(row, shuffled, null, T0.plusMinutes(1), 900_000L);
        assertEquals(7, r.getLastStepSeq(), "末行必须现算自最大步序");
        assertEquals(WorkflowNode.RISK_GATE.name(), r.getLastStepNode());
        assertEquals(3, r.getStepCount());
        assertEquals(ExecutionVerdict.NODE_AXIS_DRIFT, r.verdict(),
                "状态轴在 EMIT，步序轴末行在 RISK_GATE → 漂移");
    }

    @Test
    @DisplayName("ER-3b 三轨差异清单：五类差异逐一命中，且不含任何标识轴原文")
    void driftNotesCoverFiveAxes() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        row.setState(WorkflowRunState.SUCCEEDED.code());
        row.setErrorCode("WF_EXEC_TEST");
        MainlineStepPO s1 = step(row.getRunId(), 3, WorkflowNode.RETRIEVE.name());
        MainlineStepPO s2 = step(row.getRunId(), 4, WorkflowNode.AUDIT.name());
        s2.setFailureCode("TOOL_TIMEOUT");
        TwoWorkflowRunPO run = new TwoWorkflowRunPO();
        run.setRunId(row.getRunId());
        run.setTerminalNode("");
        run.setNodeCount(1);
        ExecutionRecord r = ExecutionRecord.of(row, List.of(s1, s2), run, T0.plusMinutes(1),
                900_000L);
        List<String> notes = r.driftNotes();
        assertEquals(5, notes.size(), "五类差异应逐条命中，实=" + notes);
        assertTrue(notes.stream().anyMatch(n -> n.contains("current_node")), "节点差异必须列出：" + notes);
        assertTrue(notes.stream().anyMatch(n -> n.contains("step_seq")), "步序差异必须列出：" + notes);
        assertTrue(notes.stream().anyMatch(n -> n.contains("error_code")), "失败码差异必须列出：" + notes);
        assertTrue(notes.stream().anyMatch(n -> n.contains("terminal_node")), "终态节点差异必须列出：" + notes);
        assertTrue(notes.stream().anyMatch(n -> n.contains("node_count")), "台账节点数差异必须列出：" + notes);
        for (String n : notes) {
            assertFalse(n.contains(row.getRunId()), "结论项不得含标识轴原文：" + n);
            assertFalse(n.contains("WFS-"), "结论项不得含标识轴前缀：" + n);
            assertFalse(n.contains("two-fixture"), "结论项不得含租户键原文：" + n);
        }
        assertEquals(ExecutionVerdict.TERMINAL_CONSISTENT, r.verdict(),
                "差异只报不修：漂移清单不得改变判定（DEC-08 甲）");
    }

    @Test
    @DisplayName("ER-3b2 三轨一致时差异清单为空（禁把正常链路报成噪声）")
    void driftNotesEmptyOnConsistentTriple() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        MainlineStepPO s1 = step(row.getRunId(), row.getStepSeq(), WorkflowNode.RETRIEVE.name());
        ExecutionRecord r = ExecutionRecord.of(row, List.of(s1), null, T0.plusMinutes(1), 900_000L);
        assertEquals(List.of(), r.driftNotes(), "同轴同值必须零差异，实=" + r.driftNotes());
    }

    @Test
    @DisplayName("ER-3c 摘要轴只回读不再截断（写侧闸是唯一权威）")
    void summaryAxisIsReadBack() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH; i++) {
            sb.append('x');
        }
        row.setErrorSummary(sb.toString());
        ExecutionRecord r = ExecutionRecord.of(row, List.of(), null, T0.plusMinutes(1), 900_000L);
        assertEquals(WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH, r.getErrorSummary().length());
        assertTrue(r.summaryAtColumnLimit(), "触顶必须可观测（供交付物①披露）");
        assertEquals(sb.length(), r.getErrorSummary().length(), "本包不得二次截断");
    }

    // ==================== ER-4 负向闸 ====================

    @Test
    @DisplayName("ER-4a 入参负向：空行／空时刻／负阈值／未知状态一律拒装配")
    void rejectsBadInputs() {
        assertThrows(NullPointerException.class,
                () -> ExecutionRecord.of(null, List.of(), null, T0, 1L));
        WorkflowStatePO row = openRow(0, WorkflowNode.AUTHZ);
        assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(row, List.of(), null, null, 1L), "禁隐式时钟");
        assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(row, List.of(), null, T0, -1L), "阈值不可为负");
        WorkflowStatePO unknown = openRow(0, WorkflowNode.AUTHZ);
        unknown.setState("NOT_A_STATE");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(unknown, List.of(), null, T0, 1L));
        assertTrue(ex.getMessage().startsWith("WF_EXEC_REJECT_STATE_UNKNOWN"), "实=" + ex.getMessage());
    }

    @Test
    @DisplayName("ER-4b 身份轴负向：空租户／空用户／非法 runId 形态即拒（形态规则单源）")
    void rejectsBadIdentityAxes() {
        WorkflowStatePO blankTenant = openRow(0, WorkflowNode.AUTHZ);
        blankTenant.setTenantId("  ");
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(blankTenant, List.of(), null, T0, 1L)).getMessage()
                .startsWith("WF_EXEC_REJECT_IDENTITY_BLANK"));
        WorkflowStatePO blankUser = openRow(0, WorkflowNode.AUTHZ);
        blankUser.setUserId(null);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(blankUser, List.of(), null, T0, 1L)).getMessage()
                .startsWith("WF_EXEC_REJECT_IDENTITY_BLANK"));
        WorkflowStatePO badRun = openRow(0, WorkflowNode.AUTHZ);
        badRun.setRunId("WFS-zzzz");
        assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(badRun, List.of(), null, T0, 1L),
                "runId 形态必须过 state 包权威闸，本包不得放行");
    }

    @Test
    @DisplayName("ER-4c CAS 凭据负向：version 为 null／负、step_seq 为 null 一律拒")
    void rejectsBrokenCasHandle() {
        WorkflowStatePO noVersion = openRow(0, WorkflowNode.AUTHZ);
        noVersion.setVersion(null);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(noVersion, List.of(), null, T0, 1L)).getMessage()
                .startsWith("WF_EXEC_REJECT_VERSION_BLANK"));
        WorkflowStatePO negVersion = openRow(0, WorkflowNode.AUTHZ);
        negVersion.setVersion(-3);
        assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(negVersion, List.of(), null, T0, 1L));
        WorkflowStatePO noStep = openRow(0, WorkflowNode.AUTHZ);
        noStep.setStepSeq(null);
        assertThrows(IllegalArgumentException.class,
                () -> ExecutionRecord.of(noStep, List.of(), null, T0, 1L));
    }

    @Test
    @DisplayName("ER-4d 空步序入参按零行处理（null 不抛，禁 NPE 逃逸到扫描面）")
    void nullStepListIsTreatedAsZeroRows() {
        ExecutionRecord r = ExecutionRecord.of(openRow(0, WorkflowNode.AUTHZ), null, null,
                T0.plusMinutes(1), 900_000L);
        assertEquals(0, r.getStepCount());
        assertEquals("", r.getLastStepNode());
        assertFalse(r.runLedgerPresent());
        assertEquals(0, r.getRunNodeCount());
    }

    // ==================== ER-5 确定性与可重放 ====================

    @Test
    @DisplayName("ER-5a 同输入两次装配：判定、年龄、toString 逐项相同（可重放证据的前提）")
    void assemblyIsDeterministic() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        List<MainlineStepPO> steps = List.of(step(row.getRunId(), 2, WorkflowNode.RETRIEVE.name()));
        ExecutionRecord a = ExecutionRecord.of(row, steps, null, T0.plusMinutes(5), 60_000L);
        ExecutionRecord b = ExecutionRecord.of(row, steps, null, T0.plusMinutes(5), 60_000L);
        assertEquals(a.verdict(), b.verdict());
        assertEquals(a.getAgeMillis(), b.getAgeMillis());
        assertEquals(a.toString(), b.toString());
        assertEquals(a.driftNotes(), b.driftNotes());
    }

    @Test
    @DisplayName("ER-5b 时钟后移只改年龄，不改已收口行的判定")
    void clockAdvanceOnlyAffectsOpenRows() {
        WorkflowStatePO closed = terminalRow();
        MainlineStepPO aligned = step(closed.getRunId(), closed.getStepSeq(),
                closed.getCurrentNode());
        ExecutionRecord early = ExecutionRecord.of(closed, List.of(aligned), null, T0, 1L);
        ExecutionRecord late = ExecutionRecord.of(closed, List.of(aligned), null, T0.plusYears(2), 1L);
        assertSame(early.verdict(), late.verdict());
        assertTrue(late.getAgeMillis() > early.getAgeMillis(), "年龄随观测时钟单调增长（事实轴保留）");
        assertTrue(late.stale(), "陈旧位本身是事实（阈值 1ms＋两年年龄）");
        assertEquals(ExecutionVerdict.TERMINAL_CONSISTENT, late.verdict(),
                "但终态判定先命中：陈旧不得把已收口行拉回恢复候选集");
    }

    @Test
    @DisplayName("ER-5c 结论件计数自洽：分桶合计＝扫描行数，动作超桶即抛")
    void outcomeCountsAreSelfConsistent() {
        java.util.Map<ExecutionVerdict, Integer> counts = new java.util.EnumMap<>(
                ExecutionVerdict.class);
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            counts.put(v, 0);
        }
        counts.put(ExecutionVerdict.STALE_UNFINISHED, 2);
        counts.put(ExecutionVerdict.IN_FLIGHT, 3);
        ExecutionScanOutcome ok = new ExecutionScanOutcome(TENANT, T0, 900_000L, 5, counts,
                2, 0, 0, 0, List.of("WF_EXEC_REJECT_NODE_UNKNOWN"));
        ok.assertConsistent();
        assertEquals(5, ok.totalByVerdict());
        assertEquals(2, ok.countOf(ExecutionVerdict.STALE_UNFINISHED));
        assertTrue(ok.staleGateActive());
        ExecutionScanOverflowCheck.assertOverflowThrows(counts, T0);
    }

    @Test
    @DisplayName("ER-5d 结论件不得外泄标识轴：含 32 位以上十六进制的结论项即拒")
    void outcomeRejectsIdentifierLeak() {
        assertThrows(IllegalArgumentException.class,
                () -> new ExecutionScanOutcome(TENANT, T0, 1L, 0,
                        Collections.emptyMap(), 0, 0, 0, 0,
                        List.of("WF_EXEC_ROW_ABSENT 疑似 WFS-" + "a".repeat(32))),
                "结论项含裸 hex 必须拒收");
        assertThrows(IllegalArgumentException.class,
                () -> new ExecutionScanOutcome(TENANT, T0, 1L, 0,
                        Collections.emptyMap(), 0, 0, 0, 0, List.of("  ")),
                "空白结论项必须拒收");
        assertThrows(NullPointerException.class,
                () -> new ExecutionScanOutcome(null, T0, 1L, 0,
                        Collections.emptyMap(), 0, 0, 0, 0, List.of("X")));
    }

    // ==================== ER-6 与在册权威件的接线 ====================

    @Test
    @DisplayName("ER-6a 收口目标态对四枚非终态全部合法（EXPIRED 出边实测，禁第二套矩阵）")
    void expiredEdgeExistsFromEveryOpenState() {
        for (WorkflowRunState from : WorkflowRunState.openStates()) {
            assertTrue(WorkflowStateTransitions.isLegal(from, WorkflowRunState.EXPIRED),
                    "统计口径：openStates 到 EXPIRED 的合法边必须齐备，缺=" + from);
        }
        for (WorkflowRunState t : WorkflowRunState.terminalStates()) {
            assertFalse(WorkflowStateTransitions.isLegal(t, WorkflowRunState.EXPIRED),
                    "终态出边必须为空：" + t);
        }
    }

    @Test
    @DisplayName("ER-6b 事件键可机检：由在册派生法得键，本包零第二套键形")
    void eventKeyIsSingleSourced() {
        WorkflowStatePO row = openRow(0, WorkflowNode.RETRIEVE);
        String key = WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.EXPIRED,
                WorkflowNode.RETRIEVE);
        assertTrue(WorkflowStateEventPolicy.isValidKey(key), "派生键必须过在册形态闸：" + key);
        ExecutionRecord r = ExecutionRecord.of(row, List.of(), null, T0, 0L);
        assertTrue(r.eventKeyWellFormed(), "夹具行的键本身也必须可机检");
    }

    @Test
    @DisplayName("ER-6c 收口摘要可入库：过 state 包脱敏闸且远低于 512 列宽")
    void closureSummaryIsPolicyClean() {
        String summary = ExecutionRecoveryService.SUMMARY_STALE_EXPIRED;
        WorkflowStateEventPolicy.requireNoSensitive(summary);
        assertFalse(WorkflowStateRecorder.summaryTruncated(summary), "收口摘要不得触发截断");
        assertTrue(summary.length() < WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH / 2);
        assertFalse(summary.contains("WFS-"), "摘要禁含标识轴前缀");
    }

    @Test
    @DisplayName("ER-6d 端口方法面封闭：零写方法、零 delete、集合与声明面全等")
    void portSurfaceIsClosedAndReadOnly() {
        Set<String> declared = new java.util.LinkedHashSet<>();
        for (Method m : ExecutionRecordRepository.class.getDeclaredMethods()) {
            declared.add(m.getName());
        }
        assertEquals(ExecutionRecordRepository.METHOD_SURFACE, declared,
                "统计口径：端口声明方法集必须与在册面全等，实=" + declared);
        for (String name : declared) {
            assertFalse(name.startsWith("insert") || name.startsWith("update")
                    || name.startsWith("delete") || name.startsWith("save"),
                    "读端口出现写语义方法：" + name);
        }
    }

    // ==================== 夹具 ====================

    /** 造一行 CREATED@node 的状态 PO（走 D65 唯一入口，禁手拼字段）。 */
    private static WorkflowStatePO openRow(int nonce, WorkflowNode node) {
        String runId = "WFS-" + hex(nonce);
        String key = WorkflowStateEventPolicy.keyOf(TENANT, runId, WorkflowRunState.CREATED,
                WorkflowRunState.CREATED, node.code(), WorkflowStateRecorder.INITIAL_STEP);
        return WorkflowStateMachine.open(runId, TENANT, USER, "sess-d70-exec-" + nonce, "",
                node, "trace-d70-exec-" + nonce, key, T0).row();
    }

    /** 造一行已收口的状态 PO（CREATED→RUNNING→SUCCEEDED@AUDIT，全程走在册推进）。 */
    private static WorkflowStatePO terminalRow() {
        WorkflowStatePO row = openRow(90, WorkflowNode.AUTHZ);
        WorkflowStatePO running = WorkflowStateMachine.apply(row, WorkflowRunState.RUNNING,
                WorkflowNode.AUTHZ, WorkflowStateRecorder.eventKeyFor(row, WorkflowRunState.RUNNING,
                        WorkflowNode.AUTHZ), null, null, row.getVersion(), T0.plusSeconds(1)).row();
        return WorkflowStateMachine.apply(running, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT,
                WorkflowStateRecorder.eventKeyFor(running, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.AUDIT), null, null, running.getVersion(),
                T0.plusSeconds(2)).row();
    }

    private static MainlineStepPO step(String runId, int seq, String node) {
        MainlineStepPO po = new MainlineStepPO();
        po.setRunId(runId);
        po.setTenantId(TENANT);
        po.setSessionId("sess-d70-exec");
        po.setTraceId("trace-d70-exec");
        po.setStepSeq(seq);
        po.setNodeCode(node);
        po.setPhaseCode("EVIDENCE_RETRIEVAL");
        po.setStageCode("ANSWERED");
        po.setVerdictCode("ANSWER");
        po.setFailureCode("");
        po.setInputChars(32);
        po.setStartedAt(T0);
        po.setFinishedAt(T0.plusSeconds(1));
        return po;
    }

    /** 确定性 32 位 hex（非随机：同一 nonce 同值，可重放）。 */
    private static String hex(int nonce) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            sb.append(Character.forDigit((nonce * 31 + i * 7 + 3) % 16, 16));
        }
        return sb.toString();
    }

    /** 溢出臂（嵌套件，避免把"预期抛"写进主流程造成误读）。 */
    static final class ExecutionScanOverflowCheck {

        private ExecutionScanOverflowCheck() {
        }

        static void assertOverflowThrows(java.util.Map<ExecutionVerdict, Integer> counts,
                                         LocalDateTime now) {
            ExecutionScanOutcome overflow = new ExecutionScanOutcome(TENANT, now, 1L, 5, counts,
                    3, 0, 0, 0, List.of("WF_EXEC_REJECT_NODE_UNKNOWN"));
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    overflow::assertConsistent);
            assertTrue(ex.getMessage().startsWith("WF_EXEC_COUNT_DRIFT")
                    || ex.getMessage().startsWith("WF_EXEC_ACTION_OVERFLOW"), "实=" + ex.getMessage());
            // 分桶合计与行数不符也必须抛
            ExecutionScanOutcome drift = new ExecutionScanOutcome(TENANT, now, 1L, 9, counts,
                    0, 0, 0, 0, List.of());
            assertTrue(assertThrows(IllegalStateException.class,
                    drift::assertConsistent).getMessage().startsWith("WF_EXEC_COUNT_DRIFT"));
            assertNotNull(ExecutionScanOutcome.empty(TENANT, now, 0L));
            assertNull(ExecutionScanOutcome.empty(TENANT, now, 0L).counts()
                    .get(ExecutionVerdict.IN_FLIGHT), "空结论未建桶时读法返回 null（countOf 已兜 0）");
            assertEquals(0, ExecutionScanOutcome.empty(TENANT, now, 0L).countOf(
                    ExecutionVerdict.IN_FLIGHT));
        }
    }
}
