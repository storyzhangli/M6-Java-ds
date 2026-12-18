package com.zl.d65.workflow.state.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d65.workflow.state.WorkflowStatePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_workflow_state} 的 MyBatis-Plus Mapper（DEC-01 甲，同
 * {@code TwoWorkflowRunMapper} 形制）。
 *
 * <p><b>零自定义 SQL</b>：本接口不得声明任何方法，也不得出现
 * {@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete} 或 Provider——
 * 读面只走 {@code selectList}/{@code selectCount}，写面只走 {@code insert} 与
 * {@code update(null, Wrapper)}（CAS 条件全部由 Wrapper 拼，SQL 模板不外泄）。
 * SM-6 反射断言本接口 {@code getDeclaredMethods()} 为空集。</p>
 *
 * <p><b>{@code @Mapper} 注解是装配生效面</b>：本仓 {@code @MapperScan} 命中 0，
 * 装配由主类包根 {@code com.zl.d65} 自动确定——缺注解即静默不装配（与运行台账／草稿／
 * 审批 Mapper 同一在册纪律）。因此本类的 {@code @Mapper} 缺失不会被编译发现，
 * 只在 SM-B 的容器臂里才暴露，故注解与 boot 臂同时交付。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@Mapper
public interface TwoWorkflowStateMapper extends BaseMapper<WorkflowStatePO> {
}
