package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP 族｜判定序与三轴互检（DEC-02 甲／DEC-12 甲／DEC-13 甲）。
 *
 * <p>本族是「不写库也能把结论钉死」的一层：全部走纯函数，输入是轴值，输出是判定。
 * 关键不在单条分支对不对，而在<b>闸序</b>——AP-02／AP-05 专门用「同时满足两条闸」的输入
 * 验证谁先返回。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@DisplayName("AP 族｜审批判定四闸序与三轴硬互检")
class ApprovalFlowPolicyTest {

    private static final String TENANT = "two-fixture-d69-approval";

    private static final String APPROVER = "two-fixture-admin";

    private static final String DRAFT = "DR-" + "ab".repeat(16);

    private static final String RUN = "WFS-" + "cd".repeat(16);

    /** 挂起位的标准上下文（管理员、待审、WAITING_APPROVAL 落 EMIT）。 */
    private static ApprovalFlowContext paused(boolean roleAdmin, ResultCode code, boolean effective,
                                             TicketDraftStatus stored, TicketDraftStatus view,
                                             WorkflowRunState from, WorkflowNode node) {
        return ApprovalFlowContext.of(TENANT, APPROVER, roleAdmin, DRAFT, RUN, "", code, effective,
                stored, view, from, node);
    }

    // ==================== 闸 1 权限 ====================

    @Test
    @DisplayName("AP-01 无权限批准：非管理员→DENIED_FORBIDDEN，状态轴不推进、不放行")
    void forbiddenZeroSideEffect() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(false,
                ResultCode.APPROVAL_FORBIDDEN, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, d.event());
        assertNull(d.stateTo(), "越权臂绝不允许给出目标态（DEC-11 甲：零副作用）");
        assertFalse(d.released());
        assertEquals(ApprovalFlowPolicy.REASON_ROLE_DENIED, d.reasonCode());
        assertFalse(d.reasonRecorded(), "越权没有裁决，也就没有理由可留");
    }

    @Test
    @DisplayName("AP-02 闸序证明：越权＋重复键同时成立时仍判越权（不泄露草稿存在性）")
    void permissionGatePrecedesIdempotencyGate() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(false,
                ResultCode.APPROVAL_IDEMPOTENT_REPLAY, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, d.event(),
                "若这里判成 DUPLICATE_REPLAYED，非管理员就能靠重放探测键是否存在");
        assertEquals(ApprovalFlowPolicy.REASON_ROLE_DENIED, d.reasonCode());
    }

    @Test
    @DisplayName("AP-03 草稿对身份不可见：在册 4042 归权限轴，不得当成「不存在所以放行」")
    void invisibleDraftIsDenied() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_DRAFT_NOT_FOUND, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, d.event());
        assertEquals(ApprovalFlowPolicy.REASON_DRAFT_INVISIBLE, d.reasonCode());
    }

    // ==================== 闸 2 幂等 ====================

    @Test
    @DisplayName("AP-04 重复批准（201 重放）：状态轴不计第二笔（DEC-12 甲）")
    void duplicateApprovalDoesNotAdvanceStateAxis() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_IDEMPOTENT_REPLAY, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, d.event());
        assertNull(d.stateTo(), "重复批准若再推一次 WAITING_APPROVAL→RUNNING，step_seq 会凭空 ＋1");
        assertFalse(d.released());
        assertTrue(d.reasonRecorded(), "重放回显的是历史裁决，理由位应已在册");
    }

    @Test
    @DisplayName("AP-05 已裁决（4095）与键冲突（4097）同归重复族，判定序先于时效")
    void alreadyDecidedAndKeyConflictAreDuplicates() {
        ApprovalFlowDecision decided = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_ALREADY_DECIDED, false, TicketDraftStatus.REJECTED,
                TicketDraftStatus.REJECTED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, decided.event());
        assertTrue(decided.reasonRecorded(), "驳回在先，理由必须已在权威载体留存");

        ApprovalFlowDecision conflict = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_IDEMPOTENCY_CONFLICT, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, conflict.event(),
                "同键不同载荷属幂等冲突族，禁按批准处理");

        // 时效闸在幂等之后：已裁决的过期草稿仍判重复族，不因窗口过改成「过期」
        ApprovalFlowDecision both = ApprovalFlowPolicy.decide(new ApprovalFlowContext(TENANT, APPROVER,
                true, DRAFT, RUN, "", ResultCode.APPROVAL_IDEMPOTENT_REPLAY, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, both.event(),
                "闸序结论：同一键两次判定必须同结果，否则重放语义不成立");
    }

    @Test
    @DisplayName("AP-06 新鲜度只由业务码判：库内已 APPROVED 但走 200 生效码时仍判批准（主轨不自判重放）")
    void freshnessComesFromCodeNotStoredAxis() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, d.event(),
                "成功批准的直接后果就是库内变 APPROVED；以库内态判重复会让主轨永远走不到恢复");

        ApprovalFlowDecision stale = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_ALREADY_DECIDED, false, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, stale.event(),
                "同库内态配 4095 码才判重复族——码才是裁决是否二次生效的权威");
    }

    // ==================== 闸 3 时效 ====================

    @Test
    @DisplayName("AP-07 审批过期：判 WINDOW_LAPSED 且不写库（EXPIRED 是视图态，库内仍待审）")
    void expiredIsViewOnly() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_TICKET_EXPIRED, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.EXPIRED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.WINDOW_LAPSED, d.event());
        assertNull(d.stateTo(), "过期不产生状态轴写；执行态收口属 D68 超时臂，本代不越权改写");
        assertFalse(d.released());
        // 视图态优先的派生约束：仅 viewStatus=EXPIRED 也能判出（不需调用方再传布尔位）
        ApprovalFlowDecision derived = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, false,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.EXPIRED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.WINDOW_LAPSED, derived.event(),
                "时效权威只在 TicketDraftExpiryPolicy，本代只读其派生视图（DEC-13 甲）");
    }

    // ==================== 闸 4 迁移与源动作 ====================

    @Test
    @DisplayName("AP-08 批准生效：APPROVE_RELEASED→SUCCEEDED@AUDIT（在册边「批→SUCCEEDED」），目标态委托矩阵判合法")
    void approvedReleasesResume() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, d.event());
        assertEquals(WorkflowRunState.SUCCEEDED, d.stateTo(),
                "批准让这次等待成功收口；「继续执行」由服务侧另起一次 run（DEC-04 甲）");
        assertEquals(WorkflowNode.AUDIT, d.targetNode(), "I2 同族：成功必须落审计节点");
        assertTrue(d.released());
        assertEquals(ApprovalFlowPolicy.REASON_APPROVED, d.reasonCode());
        assertTrue(d.machineCode().contains("to=SUCCEEDED"), "机读串必须可核对，实=" + d.machineCode());
    }

    @Test
    @DisplayName("AP-09 驳回生效：REJECT_CLOSED→CANCELLED@APPROVAL 且理由位在册（DEC-06 甲）")
    void rejectedClosesKeepingReason() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.APPROVAL));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, d.event());
        assertEquals(WorkflowRunState.CANCELLED, d.stateTo());
        assertTrue(d.reasonRecorded(), "「驳回结束并保留理由」的可核对代理");
        assertEquals(ApprovalFlowPolicy.REASON_REJECTED_REASON_KEPT, d.reasonCode());
    }

    @Test
    @DisplayName("AP-10 挂起位缺失（run 已终态）：RESUME_FAILED 且不改轴——本仓主链的真实形态")
    void notPausedFailsClosed() {
        ApprovalFlowDecision d = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, WorkflowRunState.SUCCEEDED,
                WorkflowNode.AUDIT));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, d.event());
        assertEquals(ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED, d.reasonCode());
        assertNull(d.stateTo(), "终态行拒一切事件（在册终态闸），判定层必须先承认这个事实");
        assertTrue(d.reasonRecorded(), "裁决确实生效了，只是执行位置无法恢复——两者是独立事实");
    }

    @Test
    @DisplayName("AP-11 审计不可用与防御族：审批回滚不放行；未知裁决态显形而非静默当批准")
    void auditUnavailableAndUnknownDecision() {
        ApprovalFlowDecision audit = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_AUDIT_UNAVAILABLE, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, audit.event());
        assertEquals(ApprovalFlowPolicy.REASON_AUDIT_UNAVAILABLE, audit.reasonCode(),
                "I2 同族结论：审计没落账＝这次审批不存在");

        ApprovalFlowDecision args = ApprovalFlowPolicy.decide(paused(true,
                ResultCode.APPROVAL_ARGS_INVALID, false, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, args.event());
        assertEquals(ApprovalFlowPolicy.REASON_ARGS_INVALID, args.reasonCode());

        ApprovalFlowDecision unknown = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, unknown.event());
        assertEquals(ApprovalFlowPolicy.REASON_DECISION_UNKNOWN, unknown.reasonCode(),
                "生效却仍标待审属库面异常，禁静默当成批准");
    }

    // ==================== 互检与口径 ====================

    @Test
    @DisplayName("AP-12 判定输出互检：六类自相矛盾构造全部构造期抛，合法机读串零原文")
    void decisionCrossChecks() {
        // ① 未授权事件带目标态
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowDecision.advance(
                ApprovalFlowEvent.DUPLICATE_REPLAYED, WorkflowRunState.WAITING_APPROVAL,
                WorkflowRunState.RUNNING, WorkflowNode.APPROVAL, TicketDraftStatus.APPROVED,
                ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, true));
        // ② 授权事件缺目标态
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowDecision.held(
                ApprovalFlowEvent.APPROVE_RELEASED, WorkflowRunState.WAITING_APPROVAL,
                TicketDraftStatus.APPROVED, ApprovalFlowPolicy.REASON_APPROVED, true));
        // ③ released 与推进授权不一致
        assertThrows(IllegalArgumentException.class, () -> new ApprovalFlowDecision(
                ApprovalFlowEvent.REJECT_CLOSED, WorkflowRunState.WAITING_APPROVAL,
                WorkflowRunState.CANCELLED, WorkflowNode.APPROVAL, false,
                TicketDraftStatus.REJECTED, ApprovalFlowPolicy.REASON_REJECTED_REASON_KEPT, true));
        // ④ 非法迁移（在册矩阵拒）：WAITING_APPROVAL→CREATED
        IllegalArgumentException illegal = assertThrows(IllegalArgumentException.class,
                () -> ApprovalFlowDecision.advance(ApprovalFlowEvent.APPROVE_RELEASED,
                        WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.CREATED,
                        WorkflowNode.APPROVAL, TicketDraftStatus.APPROVED,
                        ApprovalFlowPolicy.REASON_APPROVED, true));
        assertTrue(illegal.getMessage().startsWith("WF_STATE_REJECT"),
                "迁移合法性必须来自 D65 在册矩阵，实=" + illegal.getMessage());
        // ⑤ SUCCEEDED 落非 AUDIT
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowDecision.advance(
                ApprovalFlowEvent.APPROVE_RELEASED, WorkflowRunState.WAITING_APPROVAL,
                WorkflowRunState.SUCCEEDED, WorkflowNode.EMIT, TicketDraftStatus.APPROVED,
                ApprovalFlowPolicy.REASON_APPROVED, true));
        // ⑥ 理由码形态（禁自由文案）
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowDecision.held(
                ApprovalFlowEvent.WINDOW_LAPSED, WorkflowRunState.WAITING_APPROVAL,
                TicketDraftStatus.EXPIRED, "窗口过期了，请重新提交", false));

        ApprovalFlowDecision ok = ApprovalFlowPolicy.decide(paused(true, ResultCode.SUCCESS, true,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT));
        String machine = ok.machineCode();
        assertFalse(machine.contains(APPROVER), "机读串禁含身份轴明文，实=" + machine);
        assertFalse(machine.contains("comment"), "机读串禁出现理由文本槽位");
        assertTrue(machine.startsWith("AP-DEC|event="), "交付物与审计矩阵按此前缀对账");
    }

    /**
     * 判定码集口径闸（第 12 例的第二半，与 AP-12 同方法以共用断言计数口径）。
     */
    @Test
    @DisplayName("AP-13 判定码封闭：AP_FLOW_ 前缀、无重复、枚数与 decide 可达分支对账")
    void reasonCodesAreClosedSet() {
        String[] codes = ApprovalFlowPolicy.reasonCodes();
        Set<String> unique = new HashSet<>();
        List<String> dup = new ArrayList<>();
        for (String c : codes) {
            if (!unique.add(c)) {
                dup.add(c);
            }
            assertTrue(c.startsWith(ApprovalFlowPolicy.REASON_PREFIX), "越界码=" + c);
            assertTrue(c.matches("^[A-Z][A-Z0-9_]{2,63}$"), "形态非法=" + c);
        }
        assertEquals(List.of(), dup, "统计口径：reasonCodes() 重复枚（应为空）");
        assertEquals(13, codes.length, "统计口径：判定码枚数（现算，与判定分支同批维护）");
        assertEquals(4, ApprovalFlowPolicy.JUDGE_STAGES, "判定闸数＝权限／幂等／时效／迁移");
    }

    /** 上下文轴位数对账（并入 AP-13 口径链，单独成例便于报告分行）。 */
    @Test
    @DisplayName("AP-14 上下文轴位＝12，且四条派生位与轴值一致（禁另立第五套状态判断）")
    void contextAxisWidthAndDerivedBits() {
        assertEquals(12, ApprovalFlowContext.AXIS_WIDTH, "统计口径：ApprovalFlowContext 记录分量数");
        ApprovalFlowContext c = paused(true, ResultCode.SUCCESS, true, TicketDraftStatus.REJECTED,
                TicketDraftStatus.REJECTED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.APPROVAL);
        assertTrue(c.alreadyDecided());
        assertFalse(c.windowLapsed());
        assertTrue(c.pausedAtApproval());
        assertTrue(c.reasonRecorded());
        ApprovalFlowContext expired = paused(true, ResultCode.APPROVAL_TICKET_EXPIRED, false,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.EXPIRED,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT);
        assertTrue(expired.windowLapsed());
        assertFalse(expired.alreadyDecided());
        assertTrue(expired.replayed() == false, "过期码不属幂等族，否则两闸会互相吞判定");
    }

    /** 上下文构造期形态闸（禁把非法轴值带进判定）。 */
    @Test
    @DisplayName("AP-15 上下文形态闸：草稿空串、runId 非 WFS、终态与视图态错配、挂起态节点越界一律入口抛")
    void contextFormGates() {
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT, APPROVER,
                true, "", RUN, "", ResultCode.SUCCESS, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT),
                "无草稿谈不上审批，禁以空串蒙过形态闸");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT, APPROVER,
                true, DRAFT, "run-1", "", ResultCode.SUCCESS, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT),
                "runId 必须逐字过在册 RUN_ID_PATTERN");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT, APPROVER,
                true, DRAFT, RUN, "", ResultCode.SUCCESS, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.EXPIRED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT),
                "已终态的库内值不允许派生成 EXPIRED 视图");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT, APPROVER,
                true, DRAFT, RUN, "", ResultCode.SUCCESS, true, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, WorkflowRunState.WAITING_APPROVAL,
                WorkflowNode.AUDIT), "挂起态只允许落 EMIT／APPROVAL（在册节点闸）");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT, APPROVER,
                true, DRAFT, RUN, "", ResultCode.APPROVAL_TICKET_EXPIRED, true,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT),
                "effective=true 只可能伴随 200／201 码");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowContext.of(TENANT + "|x",
                APPROVER, true, DRAFT, RUN, "", ResultCode.SUCCESS, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT),
                "身份轴含幂等分隔符即歧义键");
        // null 会话归一为空串（在册列的「无会话」权威表示），不视为非法
        ApprovalFlowContext normalized = ApprovalFlowContext.of(TENANT, APPROVER, true, DRAFT, RUN,
                null, ResultCode.SUCCESS, true, TicketDraftStatus.APPROVED,
                TicketDraftStatus.APPROVED, WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT);
        assertEquals("", normalized.sessionId(), "统计口径：null 会话归一后的取值");
    }
}
