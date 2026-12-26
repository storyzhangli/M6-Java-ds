package com.zl.d73.workflow.route;

import com.zl.d73.workflow.route.RouteDecisionPO;

import java.util.List;
import java.util.Set;

/**
 * 分支决策台账端口（DEC-08 乙；接口面即约束面——方法集由 {@link #METHOD_SURFACE}
 * 注册表钉死，RT-8 用反射现算核对，沿用 D66 DEC-12 甲 纪律，禁"非空集"弱断言）。
 *
 * <p><b>为什么没有 {@code delete*}／{@code update*}</b>：判定行的语义是"当时判成了什么"，
 * 删改即伪造判定史。清理只发生在测试夹具收尾，走测试侧显式 SQL 并留痕
 * （沿用 D65 {@code SM-6}／D66 {@code ML-1} 的同一条纪律）。</p>
 *
 * <p><b>{@link #append} 的幂等语义与 D66 刻意不同，这里说清差别</b>：
 * {@code two_mainline_step} 的 {@code (run_id, step_seq)} 冲突等于"引擎节点重入不变量被绕过"，
 * 属库面事故，必须抛；而 {@code two_route_decision} 的 {@code trace_id} 冲突
 * 是<b>可预期</b>的——路由判定是纯函数，同一次请求重放必然得到同一结论。
 * 因此本端口对冲突做"同结论返 0 行、异结论抛"的处置：
 * 同结论重复不制造第二行（守住"一次请求一条判定"），
 * 异结论说明判定层不再是函数（存在隐藏可变态），必须炸在写入点。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public interface RouteDecisionRepository {

    /** 方法面注册表（{@code 方法名/入参个数}）。增删方法必须同时改本表并过 RT-8。 */
    Set<String> METHOD_SURFACE = Set.of(
            "append/1",
            "findByDecisionId/1",
            "findByTraceId/1",
            "countByTenant/1",
            "countByBranch/1");

    /**
     * 追加一行判定留痕。
     *
     * @return 影响行数：新行返 {@code 1}；同 {@code trace_id} 且四轴同值（幂等重放）返 {@code 0}
     * @throws IllegalArgumentException 结构校验失败（码不在册、缺必填、分值与档位不自证）
     * @throws IllegalStateException    同 {@code trace_id} 但四轴不同值（判定层不再是纯函数）
     */
    int append(RouteDecisionPO row);

    /** 按行标识读单行（第 10 枚工具的回读路径之一）；无行返空表，禁造占位行。 */
    List<RouteDecisionPO> findByDecisionId(String decisionId);

    /** 按追踪轴读单行（同键唯一，返回列表是端口纪律而非业务多义）。 */
    List<RouteDecisionPO> findByTraceId(String traceId);

    /** 租户维度计数（供夹具臂前后对账，禁用于业务判定）。 */
    long countByTenant(String tenantId);

    /** 分支维度计数（交付物②③的账面口径来源，禁 {@code information_schema.TABLE_ROWS} 估算）。 */
    long countByBranch(String branchCode);
}
