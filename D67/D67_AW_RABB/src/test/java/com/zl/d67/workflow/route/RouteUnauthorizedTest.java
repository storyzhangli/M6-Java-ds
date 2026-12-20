package com.zl.d67.workflow.route;

import com.zl.d67.workflow.model.WorkflowFailureCode;
import com.zl.d67.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-4 族｜未授权分支必须被拦截（10 例）。
 *
 * <p><b>本族的判据不止"被拒"，还有"被拒的方式"</b>：任务书写的是"检查未授权分支会被拦截"，
 * 但拦截若只是一句 200 空响应，运维拿不到任何可归因信息。因此每条都同时钉三件事：
 * ①裁决是 {@code DENIED}；②失败码是<b>该档闸自己那枚</b>在册码（{@code TOOL_DENIED_*}／
 * {@code TOOL_SIDE_EFFECT_FORBIDDEN}）；③{@code dispatched=false}——即执行体一次都没被触碰。</p>
 *
 * <p><b>"先判置信、再判权限"是本代的一条设计取舍</b>（{@link IntentRouter#route}）：
 * 低置信时连分支都不确定，先判权限会给出一句语义错误的拒绝（"你没权限查工单"，
 * 而用户其实想建单）。这条取舍的可测后果由 RT-4-09 钉住。</p>
 *
 * <p><b>路由层拦一道不是为省事，是为了不进执行体</b>；工具层的四道闸（G1 参数→G2 风险→
 * 预算→G3 权限→G4 副作用）<b>一处不放松</b>，拒绝理由里带 {@code TOOL_LAYER_RECHECK_KEPT}
 * 就是这个意思（RT-4-10 取证）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-4 族｜未授权拦截：五档闸各自归因、执行体零触碰、与置信轴先后固定")
class RouteUnauthorizedTest {

    private final IntentRouter router = new IntentRouter();

    /** 知识问答（CONTEXT 闸）：身份缺席即拒，且拒的是 CONTEXT 码。 */
    @Test
    @DisplayName("RT-4-01 知识问答轨无身份 → DENIED＋TOOL_DENIED_CONTEXT")
    void rt4_01_knowledge_qa_needs_presence() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "说明书里的装配步骤在哪页", RouteFixture.ANON));
        assertEquals(RouteBranch.KNOWLEDGE_QA, decision.branch(), "分支判定不受身份影响（先判分）");
        assertEquals(WorkflowVerdict.DENIED, decision.verdict(), RouteFixture.describe(decision));
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT, decision.failureCode());
        assertFalse(decision.dispatched(), "拒绝态必须零派发");
        assertTrue(decision.isDenied());
        assertEquals(RouteConfidence.HIGH, decision.confidence(), "拒绝不改变置信档（两轴独立）");
    }

    /** 设备状态（SCOPE 闸）：身份缺席时归因给 CONTEXT，不是 SCOPE。 */
    @Test
    @DisplayName("RT-4-02 设备状态轨无身份 → 归因 CONTEXT（不是 SCOPE），避免误导成范围问题")
    void rt4_02_scope_branch_without_identity_reports_context() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "3 号线的稼动和负载率各是多少", RouteFixture.ANON));
        assertEquals(RouteBranch.DEVICE_STATUS, decision.branch());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT, decision.failureCode(),
                "连身份都没有时把原因写成 SCOPE，会让人去查设备范围配置而查错方向");
    }

    /** 设备状态（SCOPE 闸）：在场但设备范围未开放。 */
    @Test
    @DisplayName("RT-4-03 设备状态轨在场但范围闭 → TOOL_DENIED_SCOPE")
    void rt4_03_scope_gate() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "3 号线的稼动和负载率各是多少", RouteFixture.ADMIN_NO_SCOPE));
        assertEquals(WorkflowVerdict.DENIED, decision.verdict());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_SCOPE, decision.failureCode(),
                "统计口径：SCOPE 档的在册拒绝码");
        assertFalse(decision.dispatched());
        assertEquals(RouteConfidence.HIGH, decision.confidence());
    }

    /** 工单查询（ROLE 闸）：登录但非 admin。 */
    @Test
    @DisplayName("RT-4-04 工单查询轨非管理员 → TOOL_DENIED_ROLE")
    void rt4_04_role_gate() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "查单 GX-2261 的处理进度", RouteFixture.USER));
        assertEquals(RouteBranch.TICKET_QUERY, decision.branch());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_ROLE, decision.failureCode());
        assertEquals(WorkflowVerdict.DENIED, decision.verdict());
        assertFalse(decision.dispatched());
    }

    /** 工单查询（ROLE 闸）：admin 在场即放行（正向对照，证明不是"整轨不可达"）。 */
    @Test
    @DisplayName("RT-4-05 工单查询轨 admin 在场 → 放行（拒绝是身份问题，不是分支禁用）")
    void rt4_05_role_gate_positive_control() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "查单 GX-2261 的处理进度", RouteFixture.FULL));
        assertEquals(RouteBranch.TICKET_QUERY, decision.branch());
        assertEquals(WorkflowVerdict.ANSWER, decision.verdict());
        assertTrue(decision.dispatched());
        assertNull(decision.failureCode());
    }

    /** 工单草稿（WRITE 闸）：写面未放行。 */
    @Test
    @DisplayName("RT-4-06 工单草稿轨写面未放行 → TOOL_SIDE_EFFECT_FORBIDDEN")
    void rt4_06_write_gate() {
        RouteDecision decision = router.route(RouteRequest.ofDraftIntent(
                "给这条产线开单", RouteFixture.USER));
        assertEquals(RouteBranch.TICKET_DRAFT, decision.branch());
        assertEquals(WorkflowVerdict.DENIED, decision.verdict());
        assertEquals(WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN, decision.failureCode(),
                "写面拒绝必须复用 D61 起的副作用码，禁为路由新开一枚");
        assertFalse(decision.dispatched(),
                "建单轨被拒时绝不能派发——这是本代最贵的一条不变量");
    }

    /** 工单草稿（WRITE 闸）：admin 且写面已放行即通过（admin 与写面是两轴，此处只测写面轴）。 */
    @Test
    @DisplayName("RT-4-07 写面放行后草稿轨通过，且裁决为 DEFER_TO_HUMAN 而非 ANSWER")
    void rt4_07_write_gate_passes_when_admitted() {
        RouteDecision decision = router.route(RouteRequest.ofDraftIntent(
                "给这条产线开单", RouteFixture.ADMIN_NO_SCOPE));
        assertNull(decision.failureCode(),
                "ADMIN_NO_SCOPE 的 writeAdmitted 为 true（该形只测设备范围轴），故 WRITE 闸必须放行");
        assertTrue(decision.dispatched());
        assertEquals(WorkflowVerdict.DEFER_TO_HUMAN, decision.verdict(),
                "写面放行后的裁决是转人工，不是 ANSWER——放行只表示可以进写轨，"
                        + "不表示模型有权落库");

        /* 反向补形：admin 但写面未放行 —— 管理员身份不得被当成可写凭据。 */
        RoutePrincipal adminNoWrite = RoutePrincipal.requirePresent(true, false, false);
        RouteDecision adminDraft = router.route(RouteRequest.ofDraftIntent(
                "请按模板录入故障并生成工单", adminNoWrite));
        assertEquals(RouteBranch.TICKET_DRAFT, adminDraft.branch());
        assertEquals(WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN, adminDraft.failureCode(),
                "admin 不等于可写：写面放行是独立第三轴（与 AccessGuard 的角色轴不同源）");
        assertFalse(adminDraft.dispatched());
    }

    /** 草稿轨无身份：归因 CONTEXT。 */
    @Test
    @DisplayName("RT-4-08 草稿轨无身份 → 归因 CONTEXT 而非副作用码")
    void rt4_08_draft_without_identity() {
        RouteDecision decision = router.route(RouteRequest.ofDraftIntent(
                "请按模板录入故障并生成工单", RouteFixture.ANON));
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT, decision.failureCode());
        assertFalse(decision.dispatched());
    }

    /** 置信先于权限：低置信＋无身份 → 澄清，不是拒绝。 */
    @Test
    @DisplayName("RT-4-09 先判置信再判权限：低置信无身份落澄清轨而非拒绝轨")
    void rt4_09_confidence_precedes_authorization() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "新建工单", RouteFixture.ANON));
        assertEquals(RouteBranch.CLARIFY, decision.branch());
        assertFalse(decision.isDenied(), "并列低置信不得先报权限拒绝（语义错误：还不知道他要干什么）");
        assertEquals(List.of(IntentRouter.REASON_TIE), decision.rationale());
        assertEquals("", decision.failureCodeOrBlank());
    }

    /** 拒绝态的台账形状：分支保留、码在册、派发位闭、理由含工具层复检声明。 */
    @Test
    @DisplayName("RT-4-10 拒绝行的台账形状：分支不被改写、码在册、dispatched 为派生值")
    void rt4_10_denial_row_shape() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "查单 GX-2261 的处理进度", RouteFixture.USER));
        assertTrue(decision.rationale().contains("GATE_CLOSED"), decision.rationale().toString());
        assertTrue(decision.rationale().contains("TOOL_LAYER_RECHECK_KEPT"),
                "拒绝理由必须声明工具层四道闸未被放松（路由拦一道不等于下面不拦）");

        RouteDecisionJournal journal = new RouteDecisionJournal(
                RouteFixture.repo(List.of(), 1, false),
                com.zl.d67.workflow.mainline.MainlineClock.fixed(1_700_000_000_000L, 0L));
        var row = journal.toRow(decision, RouteFixture.TRACE, RouteFixture.TENANT, null);
        assertEquals(RouteBranch.TICKET_QUERY.name(), row.getBranchCode(),
                "台账记的是「判到哪枚分支然后被哪道闸拒」，不是被拒后改写成 CLARIFY");
        assertEquals(WorkflowVerdict.DENIED.name(), row.getVerdictCode());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_ROLE.name(), row.getFailureCode());
        assertEquals("", row.getSessionId(), "无会话写空串（禁「无」/NA）");
        assertEquals(1, journal.record(decision, RouteFixture.TRACE, RouteFixture.TENANT, null),
                "合法拒绝行必须能落账（替身 Mapper 返 1）");
        assertFalse(RouteDecisionJournal.newDecisionId().equals(row.getDecisionId()),
                "每次建行现取标识，禁复用");
    }
}
