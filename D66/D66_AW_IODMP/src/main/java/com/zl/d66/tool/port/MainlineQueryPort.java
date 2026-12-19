package com.zl.d66.tool.port;

import com.zl.d66.tool.ToolCallContext;
import com.zl.d66.tool.port.model.MainlineQueryArgs;
import com.zl.d66.tool.port.model.MainlineQueryView;

import java.util.List;

/**
 * 主链台账查询端口（DEC-13 乙 净新增第 9 枚工具，对应节点契约
 * {@code com.zl.d66.workflow.contract.WorkflowContracts#AUDIT} 的只读投影）。
 *
 * <p><b>与 {@code assess_request_risk} 的实质差别</b>：后者读全局契约面（零表访问），
 * 本枚读<b>行侧账</b>（{@code two_mainline_step}），因此它必须声明数据轴与跨租户处置，
 * 不能沿用"无数据轴"那套文案。这也是本枚刻意选在收口节点（AUDIT）而不是中间节点的原因——
 * AUDIT 的账是全链唯一权威位，暴露它等于把交付物②的"可核对"承诺接到线上，
 * 而暴露中间节点会需要额外定义"执行到一半的链算什么"，那是第二套结论语义。</p>
 *
 * <p>返回恒为单枚视图（{@code maxResultItems=1}）：链的"步"是行，"查询结果"是链本身。
 * 端口方法体不得抛业务码——越权与身份缺失一律经
 * {@code RetrievalException(AUTH_*)} 上抛，由 {@code ToolInvokeService} 单点映射
 * （H5 判定权威单点，禁适配器自造拒绝码）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public interface MainlineQueryPort {

    /**
     * 按链读取步骤台账。
     *
     * @param args 入参（{@code runId} 必填）
     * @param ctx  服务端上下文（租户硬边界来源；{@code null} 表示无身份轴可核，见类注释）
     * @return 单元素列表（空账亦返回一枚 {@code stepCount=0} 的视图，禁返回空列表——
     *         空列表会被 service 判成 {@code TOOL_EMPTY}，与"链不存在"和"存在但零步"混为一谈）
     */
    List<MainlineQueryView> queryMainline(MainlineQueryArgs args, ToolCallContext ctx);
}
