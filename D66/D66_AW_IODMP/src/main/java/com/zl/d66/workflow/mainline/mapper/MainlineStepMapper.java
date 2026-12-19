package com.zl.d66.workflow.mainline.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d66.workflow.mainline.MainlineStepPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_mainline_step} 的 MyBatis-Plus Mapper（DEC-09 甲：照 D65 state 族形制，
 * 同 {@code TwoWorkflowStateMapper}）。
 *
 * <p><b>零自定义 SQL</b>：本接口不得声明任何方法，也不得出现
 * {@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete} 或 Provider——
 * 写面只走 {@code insert}，读面只走 {@code selectList}/{@code selectCount}。
 * 理由与 D65 同：SQL 模板一旦进接口，列名对账就从"PO↔DDL"两轴变成"PO↔DDL↔手写 SQL"三轴，
 * 少核一处即静默错位。ML-1 反射断言本接口 {@code getDeclaredMethods()} 为空集。</p>
 *
 * <p><b>{@code @Mapper} 是装配生效面</b>：本仓 {@code @MapperScan} 命中 0（扫描件 §7），
 * 装配由主类包根 {@code com.zl.d66} 自动确定——缺注解即静默不装配，且编译期无感，
 * 只在 boot 臂暴露，故注解与 ML-B 容器臂同时交付（与 D65 SM-B 同一条教训）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@Mapper
public interface MainlineStepMapper extends BaseMapper<MainlineStepPO> {
}
