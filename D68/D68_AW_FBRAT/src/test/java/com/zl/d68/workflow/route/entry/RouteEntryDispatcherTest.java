package com.zl.d68.workflow.route.entry;

import com.zl.d68.access.AuthContextHolder;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.route.RouteBranch;
import com.zl.d68.workflow.route.RouteDecision;
import com.zl.d68.workflow.route.RouteDecisionPO;
import com.zl.d68.workflow.route.RouteRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RE-1～RE-6｜入口派发器的判定→派发矩阵与出口计数（R2 P0-3／P0-4／P1-5）。
 *
 * <p>本族回答三个问题：① 四枚业务分支各自是否真的把请求交到了执行入口（并计一次数）；
 * ② 未授权与不支持两类出口下执行入口是否<b>一次都没被调用</b>；
 * ③ 在册的三枚低置信成因与零锚成因在入口侧落成什么不同出口。</p>
 *
 * <p>文本一律取 {@code RouteFixture} 的在册样例号；身份一律经
 * {@link AuthContextHolder} 写入（服务端形制），禁在调用点传身份参数。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
@DisplayName("RE-1..6 入口派发矩阵")
class RouteEntryDispatcherTest {

    /** ThreadLocal 身份必须逐例清空，否则下一例假绿（同 ML 族纪律）。 */
    @AfterEach
    void clearThreadIdentity() {
        AuthContextHolder.clear();
    }

    private static RouteEntryDispatcher strict(Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors) {
        return RouteEntrySupport.dispatcher(true, true, RouteEntrySupport.emptyFactsProbe(),
                executors, RouteEntrySupport.RecordingRepository.capturing());
    }

    private static RouteEntryDispatcher.EntryResult route(RouteEntryDispatcher dispatcher, String sampleId) {
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        return dispatcher.routeAtEntry(RouteEntrySupport.textOf(sampleId), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + sampleId, "");
    }

    // ==== RE-1 四分支真实派发 ====

    @Test
    @DisplayName("RE-1-01 知识问答分支判定派发，执行入口被调用一次")
    void re1_01_knowledge_dispatches_to_executor_once() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher.EntryResult result = route(strict(executors), RouteEntrySupport.KNOWLEDGE_SAMPLE);

        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome(), RouteEntrySupport.textOf("S03"));
        assertEquals(RouteBranch.KNOWLEDGE_QA, result.decision().branch());
        assertEquals(1, result.executorCalls(), "单次判定执行体调用次数必须恰为 1");
        assertEquals(1L, executors.get(RouteBranch.KNOWLEDGE_QA).calls());
        assertEquals(0L, executors.get(RouteBranch.DEVICE_STATUS).calls(), "不得串支调用");
        assertEquals(0L, executors.get(RouteBranch.TICKET_QUERY).calls());
        assertEquals(RouteEntrySupport.textOf("S03"), executors.get(RouteBranch.KNOWLEDGE_QA).lastMessage(),
                "执行入口收到的必须是本轮原文（不裁剪、不改写）");
        assertTrue(result.payload().startsWith("payload-"), "派发产物为执行入口返回值");
        assertTrue(result.decision().dispatched(), "在册派发位在 R2 之后仍由判定层给出");
    }

    @Test
    @DisplayName("RE-1-02 命中入口自身分支时不重复执行，交回调用方既有链路")
    void re1_02_own_branch_hands_back_to_caller() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher.EntryResult result = route(strict(executors), RouteEntrySupport.DEVICE_SAMPLE);

        assertEquals(RouteBranch.DEVICE_STATUS, result.decision().branch());
        assertEquals(RouteEntryDispatcher.Outcome.OWN_BRANCH, result.outcome());
        assertEquals(0, result.executorCalls(), "自身分支由调用方主链执行，派发器不得再调一次（否则双执行）");
        assertEquals(RouteEntryDispatcher.REASON_OWN_BRANCH, result.reasonCode());
        assertTrue(result.fallsBackToCaller());
        assertEquals(0L, executors.get(RouteBranch.DEVICE_STATUS).calls());
    }

    @Test
    @DisplayName("RE-1-03 工单查询分支（ADMIN）判定派发并计一次数")
    void re1_03_ticket_query_dispatches() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher.EntryResult result = route(strict(executors), RouteEntrySupport.TICKET_QUERY_SAMPLE);

        assertEquals(RouteBranch.TICKET_QUERY, result.decision().branch());
        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome());
        assertEquals(1L, executors.get(RouteBranch.TICKET_QUERY).calls());
        assertTrue(result.decision().signals().scoreOf(RouteBranch.TICKET_QUERY) > 0,
                "派发结论必须建立在真实命中的在册锚上");
    }

    @Test
    @DisplayName("RE-1-04 工单草稿分支（写面放行）判定派发，裁决为转人工而非直答")
    void re1_04_ticket_draft_dispatches_with_defer_verdict() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher.EntryResult result = route(strict(executors), RouteEntrySupport.TICKET_DRAFT_SAMPLE);

        assertEquals(RouteBranch.TICKET_DRAFT, result.decision().branch());
        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome());
        assertEquals(1L, executors.get(RouteBranch.TICKET_DRAFT).calls());
        assertEquals("DEFER_TO_HUMAN", result.decision().verdict().name(),
                "写轨的裁决轴必须是转人工，不得被入口改写成 ANSWER");
    }

    @Test
    @DisplayName("RE-1-05 累计计数按分支分轴，跨判定单调不降")
    void re1_05_counters_are_per_branch_and_monotonic() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);
        route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);
        long afterTwo = dispatcher.executorInvocationCount(RouteBranch.KNOWLEDGE_QA);

        assertEquals(2L, afterTwo);
        Map<RouteBranch, Long> totals = dispatcher.executorInvocationTotals();
        assertEquals(4, totals.size(), "统计口径：四枚业务分支各一计数轴");
        assertEquals(0L, totals.get(RouteBranch.TICKET_QUERY).longValue());
        route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);
        assertEquals(3L, dispatcher.executorInvocationCount(RouteBranch.KNOWLEDGE_QA));
    }

    // ==== RE-2 拒绝出口零执行体 ====

    @Test
    @DisplayName("RE-2-01 非管理员命中工单查询：拒绝且执行体调用次数为 0")
    void re2_01_role_gate_denies_with_zero_executor_calls() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = strict(executors);
        AuthContextHolder.restore(RouteEntrySupport.userContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.TICKET_QUERY_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "role", "");

        assertEquals(RouteEntryDispatcher.Outcome.DENIED, result.outcome());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_ROLE.name(), result.reasonCode());
        assertEquals(0, result.executorCalls());
        assertEquals(0L, executors.get(RouteBranch.TICKET_QUERY).calls(),
                "R2 验收项：路由预判拒绝时执行体调用次数必须为 0");
        assertTrue(result.decision().isDenied());
    }

    @Test
    @DisplayName("RE-2-02 无身份上下文：四枚业务分支全部落 CONTEXT 拒绝且零执行体")
    void re2_02_absent_identity_denies_all_business_branches() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = strict(executors);
        AuthContextHolder.clear();

        for (String sampleId : List.of(RouteEntrySupport.KNOWLEDGE_SAMPLE, RouteEntrySupport.DEVICE_SAMPLE,
                RouteEntrySupport.TICKET_QUERY_SAMPLE, RouteEntrySupport.TICKET_DRAFT_SAMPLE)) {
            RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                    RouteEntrySupport.textOf(sampleId), List.of(), false, null,
                    RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + sampleId, "");
            assertEquals(RouteEntryDispatcher.Outcome.DENIED, result.outcome(), sampleId);
            assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.name(), result.reasonCode(), sampleId);
        }
        long total = executors.values().stream().mapToLong(RouteEntrySupport.RecordingExecutor::calls).sum();
        assertEquals(0L, total, "四枚执行体合计调用数必须为 0（实=" + total + "）");
    }

    @Test
    @DisplayName("RE-2-03 设备范围为空的登录用户命中设备状态：SCOPE 拒绝且零执行体")
    void re2_03_scope_gate_denies() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = strict(executors);
        AuthContextHolder.restore(RouteEntrySupport.userWithoutScope());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.DEVICE_SAMPLE), List.of(), false, null,
                RouteBranch.CLARIFY, true, RouteEntrySupport.TRACE_PREFIX + "scope", "");

        assertEquals(RouteBranch.DEVICE_STATUS, result.decision().branch());
        assertEquals(RouteEntryDispatcher.Outcome.DENIED, result.outcome(),
                "ownBranch 传 CLARIFY 时 SCOPE 拒绝必须仍然成立（拒绝优先于回落）");
        assertEquals(WorkflowFailureCode.TOOL_DENIED_SCOPE.name(), result.reasonCode());
        assertEquals(0L, executors.get(RouteBranch.DEVICE_STATUS).calls());
    }

    @Test
    @DisplayName("RE-2-04 写面未放行时草稿分支拒绝，且拒绝码为副作用禁码")
    void re2_04_write_gate_denies_when_not_admitted() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(false, true,
                RouteEntrySupport.emptyFactsProbe(), executors,
                RouteEntrySupport.RecordingRepository.capturing());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.TICKET_DRAFT_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "write", "");

        assertEquals(RouteEntryDispatcher.Outcome.DENIED, result.outcome());
        assertEquals(WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN.name(), result.reasonCode());
        assertEquals(0L, executors.get(RouteBranch.TICKET_DRAFT).calls());
    }

    @Test
    @DisplayName("RE-2-05 平台未启身份体系时预判拒绝降级为建议，结论仍入台账")
    void re2_05_advisory_denial_when_identity_baseline_absent() {
        RouteEntrySupport.RecordingRepository repository = RouteEntrySupport.RecordingRepository.capturing();
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(false, false,
                RouteEntrySupport.emptyFactsProbe(), executors, repository);
        AuthContextHolder.clear();

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.TICKET_QUERY_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "advisory", "");

        assertEquals(RouteEntryDispatcher.Outcome.ADVISORY_DENIED, result.outcome());
        assertTrue(result.fallsBackToCaller(), "本地形态下路由层不得比平台授权基线更严");
        assertEquals(0, result.executorCalls());
        assertEquals(1, repository.rows.size(), "降级不等于不记账：判定行必须仍在");
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.name(), repository.rows.get(0).getFailureCode());
    }

    @Test
    @DisplayName("RE-2-06 拒绝出口的判定行携带在册失败码，派发出口失败码为空槽")
    void re2_06_ledger_failure_axis_matches_outcome() {
        RouteEntrySupport.RecordingRepository repository = RouteEntrySupport.RecordingRepository.capturing();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.emptyFactsProbe(), RouteEntrySupport.fourExecutors(), repository);
        AuthContextHolder.restore(RouteEntrySupport.userContext());
        dispatcher.routeAtEntry(RouteEntrySupport.textOf(RouteEntrySupport.TICKET_QUERY_SAMPLE), List.of(),
                false, null, RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "a", "");
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        dispatcher.routeAtEntry(RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE), List.of(),
                false, null, RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "b", "");

        assertEquals(2, repository.rows.size());
        RouteDecisionPO denied = repository.rows.get(0);
        RouteDecisionPO dispatched = repository.rows.get(1);
        assertFalse(denied.getFailureCode().isBlank(), "拒绝行必须带码");
        assertEquals(com.zl.d68.workflow.route.MybatisRouteDecisionRepository.NO_FAILURE,
                dispatched.getFailureCode(), "派发行的失败码槽取在册空值占位（口径＝NO_FAILURE，非手填）");
        assertEquals(RouteBranch.TICKET_QUERY.name(), denied.getBranchCode());
        assertEquals(RouteBranch.KNOWLEDGE_QA.name(), dispatched.getBranchCode());
    }

    // ==== RE-3 UNSUPPORTED 受控出口 ====

    @Test
    @DisplayName("RE-3-01 零锚且零事实轴的请求落 UNSUPPORTED，执行体零调用")
    void re3_01_silent_and_factless_request_exits_as_unsupported() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher.EntryResult result = route(strict(executors), RouteEntrySupport.SILENT_SAMPLE);

        assertEquals(RouteEntryDispatcher.Outcome.UNSUPPORTED, result.outcome());
        assertEquals(RouteEntryDispatcher.REASON_UNSUPPORTED, result.reasonCode());
        assertEquals(0, result.executorCalls());
        assertEquals("NO_ANCHOR_HIT", result.decision().rationale().get(0),
                "判定层成因仍是在册三码之一（本件未新增路由规则）");
        assertTrue(result.payload().contains("在册能力面"), "受控出口必须外显能力面，禁只回一句模糊澄清");
        assertTrue(result.decision().isClarify(), "不支持出口不扩路由分支枚举：分支轴仍是兜底轨");
    }

    @Test
    @DisplayName("RE-3-02 并列歧义仍落澄清轨，不得被判成不支持")
    void re3_02_anchor_tie_stays_in_clarify_track() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.TIE_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "tie", "");

        assertEquals(RouteEntryDispatcher.Outcome.CLARIFY, result.outcome());
        assertEquals("ANCHOR_TIE", result.reasonCode());
        assertTrue(result.fallsBackToCaller());
    }

    @Test
    @DisplayName("RE-3-03 有事实轴时即使零词面锚也不得判不支持")
    void re3_03_fact_axis_blocks_unsupported_exit() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.faultFactsProbe(), executors,
                RouteEntrySupport.RecordingRepository.capturing());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.SILENT_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "facts", "");

        assertFalse(result.outcome() == RouteEntryDispatcher.Outcome.UNSUPPORTED,
                "事实轴非空＝在册面内的信息不足，应走澄清而非不支持");
        assertEquals(0L, executors.get(RouteBranch.TICKET_QUERY).calls());
    }

    @Test
    @DisplayName("RE-3-04 未登记事实投影位时 UNSUPPORTED 整体关闭（缺结论不等于空结论）")
    void re3_04_unsupported_requires_fact_evaluation() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true, null, executors,
                RouteEntrySupport.RecordingRepository.capturing());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.SILENT_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "noprobe", "");

        assertFalse(dispatcher.factsProbeRegistered());
        assertEquals(RouteEntryDispatcher.Outcome.CLARIFY, result.outcome(),
                "无事实结论时保守回落澄清轨，禁把【未知】当成【不支持】");
    }

    @Test
    @DisplayName("RE-3-05 空文本与空白文本按既有形制落澄清轨，不算不支持")
    void re3_05_blank_input_is_not_unsupported() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry("   ", List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "blank", "");

        assertEquals(RouteEntryDispatcher.Outcome.CLARIFY, result.outcome());
        assertEquals("NO_ANCHOR_HIT", result.reasonCode());
    }

    @Test
    @DisplayName("RE-3-06 同会话历史里存在在册锚时，本轮零锚句仍走澄清轨（延续语义）")
    void re3_06_history_anchor_suppresses_unsupported() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.SILENT_SAMPLE),
                List.of(RouteEntrySupport.textOf(RouteEntrySupport.DEVICE_SAMPLE)), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "hist", "");

        assertEquals(RouteEntryDispatcher.Outcome.CLARIFY, result.outcome(),
                "设备会话里补一句闲聊式话语，正确处置是追问而非宣布不支持");
    }

    // ==== RE-4 执行体异常与缺件 ====

    @Test
    @DisplayName("RE-4-01 执行体抛错按受控出口收口，异常不外抛且计数已计入")
    void re4_01_executor_failure_is_contained() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        executors.get(RouteBranch.KNOWLEDGE_QA).failWith(new IllegalStateException("RE_FIXTURE_BOOM"));
        RouteEntryDispatcher dispatcher = strict(executors);

        RouteEntryDispatcher.EntryResult result = route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);

        assertEquals(RouteEntryDispatcher.Outcome.EXECUTOR_FAILED, result.outcome());
        assertTrue(result.reasonCode().startsWith(RouteEntryDispatcher.REASON_EXECUTOR_FAILED));
        assertTrue(result.reasonCode().contains("IllegalStateException"), "原因码须可定位异常类型");
        assertNull(result.payload(), "异常出口不得留下半截产物");
        assertEquals(1, result.executorCalls(), "已发生的调用必须计入（禁为了断言而回滚计数）");
        assertTrue(result.outcome().mustRefuse());
    }

    @Test
    @DisplayName("RE-4-02 分支放行但该分支无执行体时回落调用方，不误判为拒绝")
    void re4_02_missing_executor_falls_back() {
        RouteEntryDispatcher dispatcher = new RouteEntryDispatcher(
                new com.zl.d68.workflow.route.IntentRouter(), new com.zl.d68.workflow.route.IntentScorer(),
                null, () -> true, () -> true);
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "absent", "");

        assertEquals(RouteEntryDispatcher.Outcome.EXECUTOR_ABSENT, result.outcome());
        assertEquals(RouteEntryDispatcher.REASON_EXECUTOR_ABSENT, result.reasonCode());
        assertTrue(result.fallsBackToCaller());
        assertFalse(result.outcome().mustRefuse());
        assertEquals(List.of(), dispatcher.registeredBranches(), "统计口径：未登记任何执行入口");
    }

    @Test
    @DisplayName("RE-4-03 跨分支派发关闭时一律交回调用方（灰度与回退位）")
    void re4_03_dispatch_switch_off_hands_everything_back() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = strict(executors);
        AuthContextHolder.restore(RouteEntrySupport.adminContext());

        RouteEntryDispatcher.EntryResult result = dispatcher.routeAtEntry(
                RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE), List.of(), false, null,
                RouteBranch.DEVICE_STATUS, false, RouteEntrySupport.TRACE_PREFIX + "off", "");

        assertEquals(RouteEntryDispatcher.Outcome.OWN_BRANCH, result.outcome());
        assertEquals(0L, executors.get(RouteBranch.KNOWLEDGE_QA).calls());
    }

    // ==== RE-5 台账尽力写入 ====

    @Test
    @DisplayName("RE-5-01 台账写失败只让失败可见，不改变判定结论")
    void re5_01_journal_failure_is_visible_but_not_blocking() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.emptyFactsProbe(), executors,
                RouteEntrySupport.RecordingRepository.alwaysFailing());

        RouteEntryDispatcher.EntryResult result = route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);

        assertEquals(RouteEntryDispatcher.Outcome.DISPATCHED, result.outcome(), "台账故障不得改判定");
        assertEquals(0L, dispatcher.journalAppendCount());
        assertEquals(1L, dispatcher.journalFailureCount(), "失败必须可被观测到（禁静默吞异常）");
        assertEquals(1L, executors.get(RouteBranch.KNOWLEDGE_QA).calls());
    }

    @Test
    @DisplayName("RE-5-02 台账端口缺席时判定与派发照常，计数恒为 0")
    void re5_02_works_without_journal_port() {
        Map<RouteBranch, RouteEntrySupport.RecordingExecutor> executors = RouteEntrySupport.fourExecutors();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.emptyFactsProbe(), executors, null);

        route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);

        assertEquals(0L, dispatcher.journalAppendCount());
        assertEquals(0L, dispatcher.journalFailureCount());
        assertEquals(1L, executors.get(RouteBranch.KNOWLEDGE_QA).calls());
    }

    @Test
    @DisplayName("RE-5-03 台账行的追踪轴与租户轴取自入参与服务端，不取自文本")
    void re5_03_ledger_axes_come_from_server_side() {
        RouteEntrySupport.RecordingRepository repository = RouteEntrySupport.RecordingRepository.capturing();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.emptyFactsProbe(), RouteEntrySupport.fourExecutors(), repository);
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        String trace = RouteEntrySupport.TRACE_PREFIX + "axes";

        dispatcher.routeAtEntry(RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE),
                List.of(), false, null, RouteBranch.DEVICE_STATUS, true, trace, "two-fixture-session");

        RouteDecisionPO row = repository.rows.get(0);
        assertEquals(trace, row.getTraceId(), "追踪轴与调用方同轴（与主链 runId 对齐的前提）");
        assertEquals(RouteEntrySupport.TENANT, row.getTenantId(), "租户轴取服务端上下文");
        assertEquals("two-fixture-session", row.getSessionId());
        assertTrue(row.getDecisionId().startsWith(com.zl.d68.workflow.route.RouteDecisionJournal
                .DECISION_ID_PREFIX));
        assertNotNull(row.getDecidedAt(), "行时间取注入时钟，禁组件内自取墙钟");
    }

    /**
     * RE-5-04（D68 DEC-16 乙 补 L2）｜派发投影行<b>零原文</b>的正向断言。
     *
     * <p>R2 只断了「轴值取自服务端」，没有断「文本没进来」。这两件事不等价：
     * 只要有任何一列能装下请求原文，脱敏就退化成「暂时没写」而不是「写不进去」。
     * 本例把在册 14 列逐列过一遍原文子串，并钉住文本长度是以
     * {@code inputChars} 整数承载（长度而非内容）。</p>
     */
    @Test
    @DisplayName("RE-5-04 派发投影行零原文：14 列逐列不含请求文本，长度以整数列承载")
    void re5_04_projected_row_carries_no_request_text() {
        RouteEntrySupport.RecordingRepository repository = RouteEntrySupport.RecordingRepository.capturing();
        RouteEntryDispatcher dispatcher = RouteEntrySupport.dispatcher(true, true,
                RouteEntrySupport.emptyFactsProbe(), RouteEntrySupport.fourExecutors(), repository);
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        String question = RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE);
        assertTrue(question.length() > 6, "样例文本过短则子串断言无意义，实长=" + question.length());

        dispatcher.routeAtEntry(question, List.of(), false, null,
                RouteBranch.DEVICE_STATUS, true, RouteEntrySupport.TRACE_PREFIX + "no-text",
                "two-fixture-session");
        RouteDecisionPO row = repository.rows.get(0);

        List<String> hits = new ArrayList<>();
        for (java.lang.reflect.Field field : RouteDecisionPO.class.getDeclaredFields()) {
            if (field.isSynthetic() || java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            Object value;
            try {
                value = field.get(row);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException("列不可读：" + field.getName(), ex);
            }
            if (value == null) {
                continue;
            }
            String text = String.valueOf(value);
            // 原文任取三段（头／中／尾各 6 字符）做子串探测：列宽不足以容纳整句，但足以容纳片段
            for (String probe : List.of(question.substring(0, 6),
                    question.substring(question.length() / 2, question.length() / 2 + 6),
                    question.substring(question.length() - 6))) {
                if (text.contains(probe)) {
                    hits.add(field.getName() + " 含原文片段「" + probe + "」");
                }
            }
        }
        assertEquals(List.of(), hits, "统计口径：投影 14 列内原文片段命中数（必须 0）");
        assertTrue(row.getInputChars() != null && row.getInputChars() == question.length(),
                "文本只得以长度整数入列，实=" + row.getInputChars() + "／期望=" + question.length());
        assertEquals(14, java.util.Arrays.stream(RouteDecisionPO.class.getDeclaredFields())
                        .filter(f -> !f.isSynthetic() && !java.lang.reflect.Modifier.isStatic(f.getModifiers()))
                        .count(),
                "统计口径：投影列枚数（现算，与「逐列已扫」的口径同源）");
    }

    // ==== RE-6 形制闸 ====

    @Test
    @DisplayName("RE-6-01 单次判定的执行体调用数只允许 0 或 1")
    void re6_01_result_call_arithmetic_is_closed() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        RouteDecision decision = dispatcher.routeAtEntry(RouteEntrySupport.textOf(RouteEntrySupport.KNOWLEDGE_SAMPLE),
                List.of(), false, null, RouteBranch.DEVICE_STATUS, true,
                RouteEntrySupport.TRACE_PREFIX + "shape", "").decision();

        assertThrows(IllegalStateException.class, () -> new RouteEntryDispatcher.EntryResult(
                RouteEntryDispatcher.Outcome.DISPATCHED, decision, "x", "x", 2, "t"));
        assertThrows(NullPointerException.class, () -> new RouteEntryDispatcher.EntryResult(
                RouteEntryDispatcher.Outcome.DISPATCHED, null, "x", "x", 1, "t"));
    }

    @Test
    @DisplayName("RE-6-02 兜底轨不可登记执行体，重复登记必拒")
    void re6_02_registration_surface_is_closed() {
        RouteEntryDispatcher dispatcher = new RouteEntryDispatcher(
                new com.zl.d68.workflow.route.IntentRouter(), new com.zl.d68.workflow.route.IntentScorer(),
                null, () -> true, () -> true);

        assertThrows(IllegalArgumentException.class,
                () -> dispatcher.register(RouteBranch.CLARIFY, (request, decision) -> "x"));
        dispatcher.register(RouteBranch.KNOWLEDGE_QA, (request, decision) -> "x");
        assertThrows(IllegalStateException.class,
                () -> dispatcher.register(RouteBranch.KNOWLEDGE_QA, (request, decision) -> "y"));
        assertEquals(List.of(RouteBranch.KNOWLEDGE_QA), dispatcher.registeredBranches());
    }

    @Test
    @DisplayName("RE-6-03 身份投影不接受调用方传参（公开面无身份形参）")
    void re6_03_no_public_api_accepts_identity() {
        for (java.lang.reflect.Method method : RouteEntryDispatcher.class.getMethods()) {
            for (Class<?> type : method.getParameterTypes()) {
                assertFalse(AuthContextHolder.class.isAssignableFrom(type)
                                || com.zl.d68.access.AuthContext.class.equals(type),
                        "身份只能由本件从服务端上下文自取，公开面不得接收身份对象：" + method.getName());
            }
        }
    }

    @Test
    @DisplayName("RE-6-04 trustedPrincipal 无参，且身份轴逐字来自 ThreadLocal")
    void re6_04_trusted_principal_is_zero_arg_and_context_sourced() throws Exception {
        java.lang.reflect.Method method = RouteEntryDispatcher.class.getMethod("trustedPrincipal");

        assertEquals(0, method.getParameterCount(), "无参＝没有可被自报污染的入口");
        AuthContextHolder.clear();
        assertFalse(RouteEntrySupport.dispatcher(true, true, null,
                RouteEntrySupport.fourExecutors(), null).trustedPrincipal().present());
        AuthContextHolder.restore(RouteEntrySupport.userContext());
        assertTrue(RouteEntrySupport.dispatcher(true, true, null,
                RouteEntrySupport.fourExecutors(), null).trustedPrincipal().present());
        assertFalse(RouteEntrySupport.dispatcher(true, true, null,
                RouteEntrySupport.fourExecutors(), null).trustedPrincipal().admin());
    }

    @Test
    @DisplayName("RE-6-05 判定入参形制不含身份文本位：RouteRequest 组件类型只有文本与投影对象")
    void re6_05_route_request_has_no_self_reportable_identity() {
        List<String> types = new java.util.ArrayList<>();
        for (java.lang.reflect.RecordComponent component : RouteRequest.class.getRecordComponents()) {
            types.add(component.getType().getSimpleName());
        }
        assertEquals(List.of("String", "List", "boolean", "RoutePrincipal"), types,
                "身份轴唯一形制是 RoutePrincipal 对象位（由服务端投影），无 userId／role 文本位");
    }

    @Test
    @DisplayName("RE-6-06 Outcome 枚数现算＝8，其中三枚必为受控拒绝出口")
    void re6_06_outcome_set_is_counted_not_handwritten() {
        RouteEntryDispatcher.Outcome[] values = RouteEntryDispatcher.Outcome.values();

        assertEquals(8, values.length, "统计口径：入口出口形制枚数");
        List<String> refusing = java.util.Arrays.stream(values)
                .filter(RouteEntryDispatcher.Outcome::mustRefuse).map(Enum::name).sorted().toList();
        assertEquals(List.of("DENIED", "EXECUTOR_FAILED", "UNSUPPORTED"), refusing);
    }

    /**
     * RE-6-07（D68 DEC-16 乙 补 L3）｜{@code EntryResult} 构造期闸的<b>负向</b>用例。
     *
     * <p>R2 只在正向路径上验过「decision 非空」（判定必然产出结论），
     * 于是 {@code Objects.requireNonNull(decision)} 与调用数算术闸从未被打过——
     * 没有负向用例的非空声明，等于一条未被证伪的假设：一旦哪天有人把闸删掉，
     * 全套测试照样绿。</p>
     */
    @Test
    @DisplayName("RE-6-07 出口形制构造闸：结论位与出口位缺失必拒，调用数只允许 0／1")
    void re6_07_entry_result_guards_are_negative_tested() {
        RouteEntryDispatcher dispatcher = strict(RouteEntrySupport.fourExecutors());
        AuthContextHolder.restore(RouteEntrySupport.adminContext());
        RouteEntryDispatcher.EntryResult ok =
                route(dispatcher, RouteEntrySupport.KNOWLEDGE_SAMPLE);
        RouteDecision decision = ok.decision();
        assertNotNull(decision, "正向路径必须先拿到真结论，否则下面的负向无对照");

        NullPointerException noDecision = assertThrows(NullPointerException.class,
                () -> new RouteEntryDispatcher.EntryResult(ok.outcome(), null, ok.payload(),
                        ok.reasonCode(), ok.executorCalls(), ok.traceId()));
        assertEquals("decision", noDecision.getMessage(),
                "空值位必须可机读定位（禁裸 requireNonNull）");
        NullPointerException noOutcome = assertThrows(NullPointerException.class,
                () -> new RouteEntryDispatcher.EntryResult(null, decision, ok.payload(),
                        ok.reasonCode(), ok.executorCalls(), ok.traceId()));
        assertEquals("outcome", noOutcome.getMessage());
        IllegalStateException calls2 = assertThrows(IllegalStateException.class,
                () -> new RouteEntryDispatcher.EntryResult(ok.outcome(), decision, ok.payload(),
                        ok.reasonCode(), 2, ok.traceId()));
        assertTrue(calls2.getMessage().startsWith("RT_ENTRY_CALLS_ARITHMETIC"),
                "实=" + calls2.getMessage());
        assertThrows(IllegalStateException.class,
                () -> new RouteEntryDispatcher.EntryResult(ok.outcome(), decision, ok.payload(),
                        ok.reasonCode(), -1, ok.traceId()));
        assertEquals(1, ok.executorCalls(),
                "统计口径：正向一次判定的执行体调用数（在册知识问答分支应为 1）");
    }
}
