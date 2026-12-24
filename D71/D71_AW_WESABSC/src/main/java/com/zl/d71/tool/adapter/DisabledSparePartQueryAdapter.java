package com.zl.d71.tool.adapter;

import com.zl.d71.tool.adapter.TableOrDocSourcedSparePartAdapter;
import com.zl.d71.tool.port.DataUnavailableException;
import com.zl.d71.tool.port.SparePartQueryPort;
import com.zl.d71.tool.port.model.SparePartQueryArgs;
import com.zl.d71.tool.port.model.SparePartView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;

/**
 * 备件不可用兜底适配器（v6 降档：由唯一装配实现 → <b>三档探测的档③兜底分支</b>，D-07）。
 *
 * <p>v5 前口径（恒 UNAVAILABLE 唯一实现）已被
 * {@link TableOrDocSourcedSparePartAdapter} 的档①（表格真值）/档②（文档证据）
 * 取代；本类保留为档③语义的<b>唯一权威出处</b>——三档均不可达时由新适配器
 * 委托本类抛出 {@link DataUnavailableException}（service 映射 UNSUPPORTED，
 * 禁 EMPTY），文案与 catalog v6 / schema 三方逐字一致（CT 断言锁）。
 * ticket 侧 Disabled 类本轮不动（D-07，登记 N7 另轮）。</p>
 */
public class DisabledSparePartQueryAdapter implements SparePartQueryPort {

    /** 档③异常文案（KP2：不可达≠无库存——message 不得含任何库存断言词）。public 供 CT 测试逐词锁。 */
    public static final String STAGE3_MESSAGE =
            "备件数据面未建立：表格轨（two_spare_part_stock 缺失）与文档证据轨均不可达；"
                    + "不得据此判断有货/无货（D-08 档③=UNKNOWN，禁 EMPTY/禁库存值）";

    @Override
    public List<SparePartView> querySparePart(SparePartQueryArgs args) {
        throw new DataUnavailableException(STAGE3_MESSAGE);
    }

    /**
     * @Tool 直调兼容面（非执行链路）：v6 三档语义下模型侧入口是
     * {@code ToolInvokeService}，本方法仅保留 Spring AI 注解面与文案锁，
     * 行为恒档③——装配已换装新适配器，本类不再被 executors 引用。
     */
    @Tool(name = "query_spare_part",
            description = "查询设备备件信息（三档探测）：表格档存在时返回库存真值（数量/单位/观测时点）；"
                    + "表缺失时返回语料证据片段（三要素 UNKNOWN）；全不可达时 TOOL_DATA_UNAVAILABLE。"
                    + "不得据本结果判断有货/无货。何时用：用户询问备件型号、库存或观测时点。"
                    + "何时不该用：下单采购或修改备件台账（写面被结构性禁止）。")
    public List<SparePartView> querySparePartTool(
            @ToolParam(description = "设备型号（与 partKeyword 二选一必填）。允许字母数字、空格、点、下划线、连字符，最长 64。") String deviceModel,
            @ToolParam(required = false, description = "备件关键字（与 deviceModel 二选一必填），1-64 字符，可中文。") String partKeyword,
            @ToolParam(required = false, description = "可选：限定历史表格轨/语料所属文档编号。") String documentId) {
        return querySparePart(new SparePartQueryArgs(deviceModel, partKeyword, documentId));
    }
}
