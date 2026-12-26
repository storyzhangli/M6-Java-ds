package com.zl.d73.workflow.resume.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d73.workflow.resume.ResumeTaskPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code two_approval_resume_task} 的 Mapper（<b>零声明方法</b>，只继承 {@code BaseMapper}）。
 *
 * <p><b>为什么必须写 {@code @Mapper}</b>：本仓 {@code @MapperScan} 的扫描包名在任何配置形态下
 * 都命中 0 个本代 Mapper，缺注解的接口根本不会装配成 bean，而编译与纯单测<b>全绿</b>，
 * 故障只在 Spring 启动臂暴露（本仓 RT-8／FR-9 同源教训，逐字沿用 {@code ChainAttemptMapper} 纪律）。</p>
 *
 * <p><b>零手写 SQL</b>：认领与状态推进的并发谓词（{@code version}＋{@code status}＋
 * {@code attempt_no < max_attempts}）全部落在 {@code MybatisResumeTaskRepository} 的
 * {@code LambdaUpdateWrapper} 上，测试侧以反射 {@code getDeclaredMethods()} 断言本接口恒空。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@Mapper
public interface ResumeTaskMapper extends BaseMapper<ResumeTaskPO> {
}
