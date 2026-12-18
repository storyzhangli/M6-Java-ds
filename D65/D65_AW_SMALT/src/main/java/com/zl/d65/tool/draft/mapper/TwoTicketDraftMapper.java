package com.zl.d65.tool.draft.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d65.tool.draft.TwoTicketDraftPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_ticket_draft} 的 MyBatis-Plus Mapper（任务书 §7.1 N6）。
 *
 * <p><b>零自定义 SQL</b>：本接口不得出现 {@code @Select}/{@code @Insert}/{@code @Update}/
 * {@code @Delete} 或 {@code @SelectProvider}——写面只走 {@code BaseMapper#insert} 单语句，
 * 读面只走 {@code selectList/selectCount}（任务书 §5.2 I1/I5 与 §13-10：
 * 手写 SQL 会绕开 {@code AuthContext} 的 Java 层注入，形成「租户轴仅 SQL 文本可见」的假防线）。</p>
 *
 * <p>{@code @Mapper} 注解是装配生效面：本仓 {@code @MapperScan} 命中数为 0（P0 §3-D2 实测），
 * 扫描范围由 MyBatis-Plus starter 以主类包根 {@code com.zl.d65} 自动确定，
 * 因此缺注解即静默不装配——与 {@code PromptTemplateVersionMapper} 保持同一形态。</p>
 *
 * <p>继承而来的 {@code updateById}/{@code deleteById} 等写方法<b>只许存在、不许被调用</b>：
 * 约束点在 {@code TicketDraftRepository} 接口面与 {@code MybatisTicketDraftRepository}
 * 实现面（T7 反射断言），残留风险与缓解见 ADR 第 8 节。</p>
 */
@Mapper
public interface TwoTicketDraftMapper extends BaseMapper<TwoTicketDraftPO> {
}
