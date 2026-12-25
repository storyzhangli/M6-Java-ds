package com.zl.d72.workflow.route;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteConfidence;
import com.zl.d72.workflow.route.RouteSignals;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_route_decision} 的持久化对象（DEC-08 乙 建表；建表脚本
 * {@code src/main/resources/db/schema-two-route-decision.sql}；<b>14 字段 ↔ 14 列</b>，
 * 由 RT-8 逐列现算对账）。
 *
 * <p><b>每一列都显式写 {@code @TableField}，不靠驼峰→下划线推定</b>（沿用 D66 DEC-08 甲 纪律）：
 * 推定映射的问题是"改列名忘了改推定"会静默错位，显式声明在列名拼错时直接由对账测试现扫 DDL 报错。</p>
 *
 * <p><b>比 {@code two_mainline_step} 更严的敏感面</b>：本类连"命中了哪些锚点词"都不落库——
 * 锚点集只存在于 {@link RouteSignals} 的内存快照与证据件里。理由：一旦把命中词入列，
 * 行侧账就成了用户话语的间接副本（用户说了「工单」，账上就写着「工单」），
 * 那与"零原文"只隔一层窗户纸。本表输入侧只有 {@link #inputChars} 一个长度事实。</p>
 *
 * <p><b>没有 {@code run_id} 列</b>（与 D66 三表的关键差别）：路由判定发生在建链之前，
 * 澄清轨与拒绝轨根本不产生 run。与主链的对齐只经 {@link #traceId} 同轴，
 * 这是"四轨互检"在本代的延伸形态。</p>
 *
 * <p><b>只追加</b>：无 {@code version}、无改写口。判定的语义是"当时判成了什么"，
 * 允许改写等于允许伪造判定历史。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@Data
@NoArgsConstructor
@TableName("two_route_decision")
public class RouteDecisionPO {

    /** 自增代理主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 行标识，形如 {@code RTD-}＋32 位十六进制；第 10 枚工具按本列精确回读。 */
    @TableField("decision_id")
    private String decisionId;

    /** 追踪轴，与工具台账 {@code trace_id}／{@code two_mainline_step.trace_id} 同轴；库面唯一键。 */
    @TableField("trace_id")
    private String traceId;

    /** 租户，来自服务端 {@code AuthContext}，禁自报；夹具行以 {@code two-fixture-} 打头。 */
    @TableField("tenant_id")
    private String tenantId;

    /** 会话关联（真名对齐 {@code ChatSessionPO.sessionId}）；无会话写<b>空串</b>。 */
    @TableField("session_id")
    private String sessionId;

    /** {@link RouteBranch} 枚举名（5 值封闭）。 */
    @TableField("branch_code")
    private String branchCode;

    /** {@link RouteConfidence} 枚举名（3 值封闭，整数档位而非浮点分）。 */
    @TableField("confidence_code")
    private String confidenceCode;

    /** {@code WorkflowVerdict} 枚举名（6 值封闭，在册零扩枚）。 */
    @TableField("verdict_code")
    private String verdictCode;

    /** {@code WorkflowFailureCode} 枚举名（18 值，本代零扩枚）；无失败写<b>空串</b>。 */
    @TableField("failure_code")
    private String failureCode;

    /** 主名分支累计分（整数；与 {@link #margin} 一起可反推档位，构成自证对）。 */
    @TableField("top_score")
    private Integer topScore;

    /** 主名对次名的领先枚数。 */
    @TableField("margin")
    private Integer margin;

    /** 命中的意图动词锚枚数（去重后计数，<b>不落锚词本身</b>）。 */
    @TableField("anchor_count")
    private Integer anchorCount;

    /** 本轮文本字符数（长度事实，零原文；R6 落地面）。 */
    @TableField("input_chars")
    private Integer inputChars;

    /** 判定时刻（调用方时钟注入，禁组件内取系统时钟）。 */
    @TableField("decided_at")
    private LocalDateTime decidedAt;
}
