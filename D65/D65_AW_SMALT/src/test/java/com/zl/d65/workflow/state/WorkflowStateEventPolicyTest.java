package com.zl.d65.workflow.state;

import com.zl.d65.workflow.model.WorkflowFailureCode;
import com.zl.d65.workflow.model.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-4 族｜事件键与重复事件语义（任务书 §4 行 SM-4，配额 8 例，非 boot）。
 *
 * <p>DEC-06 甲 的核心判据：「重复事件」与「并发冲突」必须是<b>两个不同信号</b>——
 * 前者返回 {@code reused}（无副作用），后者判负（SM-5）。本族证前者，SM-5 证后者。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-4 族｜WS- 事件键形态、轴校验与内存版重复事件语义")
class WorkflowStateEventPolicyTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 18, 12, 0, 0);

    private static final String TENANT = "two-fixture-tenant-sm4";

    private static final String RUN = "WFS-" + "0".repeat(32);

    @Test
    @DisplayName("SM-4-1 键形态＝WS- + 32 hex，长度 35 ≤ 列宽 64，且常量口径现算")
    void keyShape() throws Exception {
        String key = WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2);
        assertTrue(WorkflowStateEventPolicy.isValidKey(key), key);
        assertTrue(key.startsWith("WS-"));
        assertEquals(35, key.length());
        assertTrue(key.length() <= WorkflowStateEventPolicy.KEY_MAX_LENGTH);
        assertEquals("WS-", WorkflowStateEventPolicy.EVENT_PREFIX);
        assertEquals(32, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
        assertEquals(64, WorkflowStateEventPolicy.KEY_MAX_LENGTH);
        var ctor = WorkflowStateEventPolicy.class.getDeclaredConstructor();
        assertTrue(java.lang.reflect.Modifier.isPrivate(ctor.getModifiers()),
                "静态键件构造器必须 private（禁实例化，反射面自证）");
    }

    @Test
    @DisplayName("SM-4-2 同轴必同键（可重放），任一轴变化必换键（可分辨）")
    void keyIsDeterministicPerAxis() {
        String base = WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2);
        assertEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2), "同轴不同键即幂等永不命中");
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf("other-tenant", RUN,
                WorkflowRunState.CREATED, WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2));
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, "WFS-" + "1".repeat(32),
                WorkflowRunState.CREATED, WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2));
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.RUNNING,
                WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2));
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.SUCCEEDED, WorkflowNode.AUTHZ.code(), 2));
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.RUNNING, WorkflowNode.CLASSIFY.code(), 2));
        assertNotEquals(base, WorkflowStateEventPolicy.keyOf(TENANT, RUN, WorkflowRunState.CREATED,
                WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 3),
                "stepSeq 必须入键，否则同边不同步不可分辨");
    }

    @Test
    @DisplayName("SM-4-3 轴缺失即拒建键（租户／runId／节点各一臂，_IDENTITY_BLANK）")
    void blankAxisRejected() {
        for (String[] arm : new String[][]{{null, RUN, "AUTHZ"}, {"  ", RUN, "AUTHZ"},
                {TENANT, null, "AUTHZ"}, {TENANT, "", "AUTHZ"}, {TENANT, RUN, null},
                {TENANT, RUN, " "}}) {
            WorkflowRunState from = WorkflowRunState.CREATED;
            WorkflowRunState to = WorkflowRunState.RUNNING;
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateEventPolicy.keyOf(arm[0], arm[1], from, to, arm[2], 2));
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_IDENTITY_BLANK"), ex.getMessage());
        }
    }

    @Test
    @DisplayName("SM-4-4 轴值含分隔符 | 即拒（防不同元组拼出同一串）")
    void separatorInAxisRejected() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.keyOf("a|b", RUN, WorkflowRunState.CREATED,
                        WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2));
        assertTrue(ex.getMessage().contains("分隔符"), ex.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.keyOf(TENANT, "WFS-x|y", WorkflowRunState.CREATED,
                        WorkflowRunState.RUNNING, WorkflowNode.AUTHZ.code(), 2));
        assertEquals("|", WorkflowStateEventPolicy.AXIS_SEPARATOR);
    }

    @Test
    @DisplayName("SM-4-5 越界即抛不静默截断（_EVENT_OVERFLOW）")
    void overflowIsRejectedNotTruncated() {
        String tooLong = "WS-" + "a".repeat(62);
        assertEquals(65, tooLong.length());
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateEventPolicy.requireValidKey(tooLong));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_EVENT_OVERFLOW"), ex.getMessage());
        String boundary = "WS-" + "a".repeat(32);
        assertDoesNotThrow(() -> WorkflowStateEventPolicy.requireValidKey(boundary));
    }

    @Test
    @DisplayName("SM-4-6 形态非法即拒（错前缀／短主体／大写 hex 一律 _EVENT_BLANK）")
    void malformedKeyRejected() {
        for (String bad : new String[]{"AP-0123456789abcdef0123456789abcdef",
                "WS-0123456789abcdef0123456789abcdef0123456789".substring(0, 20),
                "WS-ABCDEF0123456789ABCDEF0123456789", "WS-0123456789abcdef0123456789abcde",
                "wS-0123456789abcdef0123456789abcdef"}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> WorkflowStateEventPolicy.requireValidKey(bad), "应拒：" + bad);
            assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_EVENT_BLANK"), ex.getMessage());
        }
    }

    @Test
    @DisplayName("SM-4-7 重复事件返回 reused 且零副作用（version／step_seq／updated_at 全部不变）")
    void duplicateEventIsReusedWithoutSideEffect() {
        WorkflowStatePO created = created();
        String key = WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                WorkflowNode.CLASSIFY);
        WorkflowStateMachine.Outcome first = WorkflowStateMachine.apply(created,
                WorkflowRunState.RUNNING, WorkflowNode.CLASSIFY, key, null, "首次生效",
                created.getVersion(), T0.plusSeconds(1));
        assertTrue(first.row().getErrorSummary().contains("首次生效"));
        WorkflowStateMachine.Outcome again = WorkflowStateMachine.apply(first.row(),
                WorkflowRunState.RUNNING, WorkflowNode.CLASSIFY, key, null, "首次生效",
                first.row().getVersion(), T0.plusSeconds(99));
        assertTrue(again.reused(), "同键同载荷必须判为重放");
        assertSame(first.row(), again.row(), "重放必须返回原行对象，不得产生新值");
        assertEquals(WorkflowStateMachine.REASON_REUSED, again.reason());
        assertEquals(1, again.row().getVersion(), "重放不得推进版本");
        assertEquals(2, again.row().getStepSeq(), "重放不得推进步序");
        assertEquals(T0.plusSeconds(1), again.row().getUpdatedAt(), "重放不得改写时间戳");
    }

    @Test
    @DisplayName("SM-4-8 同键不同载荷＝篡改信号，抛 _EVENT_CONFLICT 且行保持不变")
    void sameKeyDifferentPayloadConflicts() {
        WorkflowStatePO created = created();
        String key = WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                WorkflowNode.CLASSIFY);
        WorkflowStateMachine.Outcome first = WorkflowStateMachine.apply(created,
                WorkflowRunState.RUNNING, WorkflowNode.CLASSIFY, key, null, null,
                created.getVersion(), T0.plusSeconds(1));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WorkflowStateMachine.apply(first.row(), WorkflowRunState.SUCCEEDED,
                        WorkflowNode.AUDIT, key, null, null, first.row().getVersion(),
                        T0.plusSeconds(2)));
        assertTrue(ex.getMessage().startsWith("WF_STATE_REJECT_EVENT_CONFLICT"), ex.getMessage());
        assertTrue(ex.getMessage().contains("同事件键不同载荷"), ex.getMessage());
        assertFalse(ex.getMessage().contains("two-fixture-tenant-sm4"),
                "异常文案不得回显身份原值（只给 redact 结果）：" + ex.getMessage());
        assertEquals(WorkflowRunState.RUNNING.code(), first.row().getState());
    }

    private static WorkflowStatePO created() {
        String run = "WFS-" + "7".repeat(32);
        return WorkflowStateMachine.open(run, TENANT, "two-fixture-user-sm4", "", "",
                WorkflowNode.AUTHZ, "two-fixture-trace-sm4",
                WorkflowStateEventPolicy.keyOf(TENANT, run, WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), T0).row();
    }
}
