package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.observ.ObservFinding;

/**
 * 观测记录的<b>数据来源</b>封闭集（R1 新增，任务书 P1-2 硬要求）。
 *
 * <p><b>为什么必须有这一轴</b>：初版账本只能描述「某条记录长什么样」，无法回答
 * 「这条记录是从真库／真实台账读回来的，还是测试夹具捏出来的」。验收项
 * "轨道完整性——九类轨道来源明确，无夹具冒充真实数据" 在缺此轴时永远为真，
 * 因为夹具与真实记录在 {@code ObservRecord} 上逐字同形——这就是典型的假绿入口。</p>
 *
 * <p><b>三态而非两态</b>：本仓真库臂的容器形状是 {@code app.ai.mode=mock}
 * （模型走桩，库走真库），因此一次运行里既有真实落库记录，也有"由桩产出的真实落库记录"。
 * 把这类记成 {@link #RUNTIME} 会掩盖模型面未跑真链路的事实，记成 {@link #FIXTURE}
 * 又谎报了库面真实性，故单列 {@link #MOCK}＝"容器装配＋桩模型"来源。</p>
 *
 * <p><b>纪律</b>：真实与夹具禁混桶渲染——{@code ObservationSample} 与
 * {@code EventStateTrace} 一律按来源分栏；账本对"同一轨既有 RUNTIME 又有 FIXTURE
 * 且被合并统计"出 {@link ObservFinding.Code#SOURCE_MIXED} 告警。</p>
 */
public enum ObservSource {

    /** 真库或真实台账文件读回（{@code information_schema}／仓储读口／JSONL 现读）。 */
    RUNTIME("真实运行", "run"),

    /** 测试夹具内存链（{@code ObservFixtures} 及其变异体）。 */
    FIXTURE("测试夹具", "fx"),

    /** 容器装配＋桩模型（{@code app.ai.mode=mock}）产出的落库记录。 */
    MOCK("容器桩", "mock");

    private final String cnLabel;
    private final String shortLabel;

    ObservSource(String cnLabel, String shortLabel) {
        this.cnLabel = cnLabel;
        this.shortLabel = shortLabel;
    }

    /** 交付物中文列值（禁在表格里写英文枚举名，读者口径与正文一致）。 */
    public String cnLabel() {
        return cnLabel;
    }

    /** 机读短码（证据件骨架串与断言用，稳定不随中文措辞变）。 */
    public String shortLabel() {
        return shortLabel;
    }

    /** 是否真实链路来源（含容器桩，因两者都经真实仓储写读）。 */
    public boolean fromRealPipeline() {
        return this != FIXTURE;
    }
}
