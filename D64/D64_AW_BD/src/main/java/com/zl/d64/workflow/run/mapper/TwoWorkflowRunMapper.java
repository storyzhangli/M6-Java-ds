package com.zl.d64.workflow.run.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d64.workflow.run.TwoWorkflowRunPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_workflow_run} 的 MyBatis-Plus Mapper（D64 DEC-11 乙，同
 * {@code TwoTicketApprovalMapper} 形态）。
 *
 * <p><b>零自定义 SQL</b>：不得出现 {@code @Select}/{@code @Insert}/{@code @Update}/
 * {@code @Delete} 或 Provider——读面只走 {@code selectList}/{@code selectCount}，
 * 写面只走 {@code insert} 单语句。继承而来的 {@code updateById}/{@code deleteById}
 * 只许存在、不许被调用：只追加约束点在 {@code WorkflowRunRepository} 接口面与实现面
 * （WF-4 族反射断言本类声明方法集＝空集，即零自定义方法）。</p>
 *
 * <p>{@code @Mapper} 注解是装配生效面（本仓 {@code @MapperScan} 命中 0，扫描由主类包根
 * {@code com.zl.d64} 自动确定——缺注解即静默不装配，与草稿／审批 Mapper 同一纪律）。</p>
 */
@Mapper
public interface TwoWorkflowRunMapper extends BaseMapper<TwoWorkflowRunPO> {
}
