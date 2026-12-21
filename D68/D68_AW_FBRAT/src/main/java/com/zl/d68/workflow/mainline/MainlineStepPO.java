package com.zl.d68.workflow.mainline;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d68.workflow.mainline.MainlineClock;
import com.zl.d68.workflow.mainline.MainlinePhase;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.model.WorkflowVerdict;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_mainline_step} 的持久化对象（DEC-06 乙 建表；建表脚本
 * {@code src/main/resources/db/schema-two-mainline-step.sql}；<b>14 字段 ↔ 14 列</b>，
 * 由 ML-1 族逐列现算对账）。
 *
 * <p><b>每一列都显式写 {@code @TableField}，不靠驼峰→下划线推定</b>（DEC-08 甲）：
 * 推定映射的问题是"改列名忘了改推定"会静默错位，而显式声明在列名拼错时直接由
 * 对账测试现扫 DDL 报错。本类字段名与列名的对应关系因此是可核对的常量，不是约定。</p>
 *
 * <p><b>三轴码列同表并存是本代的设计要求，不是冗余</b>：{@code node_code}（拓扑轴）、
 * {@code phase_code}（本代第四轴）、{@code stage_code}＋{@code verdict_code}（对外结论轴／裁决轴）
 * 四列一起，才能在不 join 任何表的前提下现算「固定输入→固定步序→固定阶段折叠」这条
 * 验收语句；join 别的表会把判据绑到别的表的当时状态上，重放即失真。</p>
 *
 * <p><b>零自由文本列</b>（R6 落地）：本类没有任何 message／question／answer／prompt／
 * 凭据／凭据摘要字段。输入侧只有 {@link #inputChars} 一个长度事实——这是"敏感面"从
 * 口头纪律变成库面结构的地方：无槽位即无法误写。</p>
 *
 * <p><b>只追加</b>：无 {@code version}、无 {@code updatedAt}。步行的语义是"已经发生过"，
 * 允许改写等于允许伪造执行历史；需要被推进的当前位在 {@code two_workflow_state}（D65），
 * 二者分工见建表脚本头注。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
@Data
@NoArgsConstructor
@TableName("two_mainline_step")
public class MainlineStepPO {

    /** 自增代理主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 链路标识，与 {@code two_workflow_run}/{@code two_workflow_state} 的 run 轴同值。 */
    @TableField("run_id")
    private String runId;

    /** 租户，来自服务端 {@code AuthContext}，禁自报；夹具行以 {@code two-fixture-} 打头。 */
    @TableField("tenant_id")
    private String tenantId;

    /** 会话关联（真名对齐 {@code ChatSessionPO.sessionId}）；无会话写<b>空串</b>。 */
    @TableField("session_id")
    private String sessionId;

    /** 追踪轴，与工具台账 {@code trace_id} 同轴。 */
    @TableField("trace_id")
    private String traceId;

    /** 步序号，{@code >=1}；值＝{@code WorkflowEngine} 的 {@code Step.index()+1}（单源）。 */
    @TableField("step_seq")
    private Integer stepSeq;

    /** {@link WorkflowNode} 枚举名（8 值封闭）。 */
    @TableField("node_code")
    private String nodeCode;

    /** {@link MainlinePhase} 枚举名（5 值封闭，由节点折叠单源派生，禁调用方自报）。 */
    @TableField("phase_code")
    private String phaseCode;

    /** {@link WorkflowStage} 枚举名（18 值封闭）。 */
    @TableField("stage_code")
    private String stageCode;

    /** {@link WorkflowVerdict} 枚举名（6 值封闭）。 */
    @TableField("verdict_code")
    private String verdictCode;

    /** {@link WorkflowFailureCode} 枚举名；无失败写<b>空串</b>。 */
    @TableField("failure_code")
    private String failureCode;

    /** 本步消费的过境文本字符数（长度事实，零原文）。 */
    @TableField("input_chars")
    private Integer inputChars;

    /** 本步开始时刻（{@link MainlineClock} 注入）。 */
    @TableField("started_at")
    private LocalDateTime startedAt;

    /** 本步结束时刻；建行后不得改写。 */
    @TableField("finished_at")
    private LocalDateTime finishedAt;

    /** 步耗时毫秒（由两列相减派生，<b>非库列</b>，故不参与逐列对账）。 */
    public long elapsedMillis() {
        if (startedAt == null || finishedAt == null) {
            return -1L;
        }
        return java.time.Duration.between(startedAt, finishedAt).toMillis();
    }
}
