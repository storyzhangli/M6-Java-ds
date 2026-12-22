package com.zl.d69.tool.draft.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d69.tool.draft.TwoTicketApprovalPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_ticket_approval} 的 MyBatis-Plus Mapper（任务书 §11 A5，同 {@code TwoTicketDraftMapper} 形态）。
 *
 * <p><b>零自定义 SQL</b>：不得出现 {@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete}
 * 或 Provider——读面只走 {@code selectList/selectCount}，写面只走 {@code insert} 单语句。
 * 继承而来的 {@code updateById}/{@code deleteById} 只许存在、不许被调用：I5 只追加约束点在
 * {@code TicketApprovalRepository} 接口面与实现面（T7 反射断言无 update、delete、truncate 族方法）。</p>
 *
 * <p>{@code @Mapper} 注解是装配生效面（本仓 {@code @MapperScan} 命中 0，扫描由主类包根
 * {@code com.zl.d69} 自动确定——缺注解即静默不装配，与草稿 Mapper 同一纪律）。</p>
 */
@Mapper
public interface TwoTicketApprovalMapper extends BaseMapper<TwoTicketApprovalPO> {
}
