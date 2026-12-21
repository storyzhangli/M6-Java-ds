package com.zl.d68.workflow.failure.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d68.workflow.failure.ChainAttemptPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_workflow_recovery} 的 Mapper（<b>零声明方法</b>，只继承 {@code BaseMapper}）。
 *
 * <p><b>为什么必须写 {@code @Mapper}</b>：本仓 {@code @MapperScan} 的扫描包名在<b>任何</b>
 * 配置形态下都命中 0 个本代 Mapper，缺 {@code @Mapper} 注解的接口根本不会装配成 bean——
 * 而编译与纯单测<b>全绿</b>，故障只在 Spring 启动臂暴露（本仓 RT-8/FR-9 同源教训）。
 * 因此本接口逐字沿用 {@code RouteDecisionMapper} 的形制：注解在位、零自定义方法、
 * 读写一律走 {@code BaseMapper} 的 {@code insert}/{@code selectList}/{@code selectCount}。</p>
 *
 * <p><b>零手写 SQL 的含义</b>：本接口不声明任何方法，也就不存在 {@code @Select}/{@code @Update}；
 * 结构层由 DDL 负责，行为层由 {@code MybatisChainAttemptLedger} 的 Java 闸负责，
 * 测试侧对账由反射直读 {@code getDeclaredMethods()} 断言恒空（FR-9）。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@Mapper
public interface ChainAttemptMapper extends BaseMapper<ChainAttemptPO> {
}
