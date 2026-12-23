package com.zl.d70.workflow.route.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d70.workflow.route.RouteDecisionPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_route_decision} 的 MyBatis-Plus Mapper（DEC-08 乙：照 D66
 * {@code MainlineStepMapper}／D65 {@code TwoWorkflowStateMapper} 同族形制）。
 *
 * <p><b>零自定义 SQL</b>：本接口不得声明任何方法，也不得出现
 * {@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete} 或 Provider——
 * 写面只走 {@code insert}，读面只走 {@code selectList}/{@code selectCount}。
 * 理由同前代：SQL 模板一旦进接口，列名对账就从"PO↔DDL"两轴变成"PO↔DDL↔手写 SQL"三轴，
 * 少核一处即静默错位。RT-8 反射断言本接口 {@code getDeclaredMethods()} 为空集。</p>
 *
 * <p><b>{@code @Mapper} 是装配生效面</b>：本仓 {@code @MapperScan} 命中 0，
 * 装配由主类包根 {@code com.zl.d70} 自动确定——缺注解即静默不装配且编译期无感，
 * 只在 boot 臂暴露，故注解与 RT-B 容器臂同时交付（D65 SM-B／D66 ML-B 的在册教训）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@Mapper
public interface RouteDecisionMapper extends BaseMapper<RouteDecisionPO> {
}
