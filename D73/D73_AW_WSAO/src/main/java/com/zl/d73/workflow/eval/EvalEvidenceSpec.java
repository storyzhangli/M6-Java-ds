package com.zl.d73.workflow.eval;

import com.zl.d73.workflow.eval.EvalCorpus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 证据轴预期（DEC-07 甲：证据唯一权威＝在册语料 {@code knowledge/equipment-fault-corpus.json}）。
 *
 * <p><b>为什么不引入"证据分数"或向量相似度</b>：评测集要能被人复核。一旦证据判据变成
 * 连续分，同一句话在依赖升级或重建索引后就会翻面，首轮结果不可复现。本轴只用
 * <b>字面包含</b>这一种关系：{@link #queryTerms()} 全部出现在同一 chunk 的
 * 「标题＋章节＋摘录」拼接文本内即算命中——命中集可直接在语料文件里点数复核。</p>
 *
 * <p><b>正反两向都是硬断言</b>：{@link #requireHit()} 为真时要求"命中数不少于
 * {@link #minChunks()} 且声明的 chunkId 全在命中集内"；为假时要求"命中集为空"。二者都不可退化为"不检查"，
 * 否则 {@code NO_EVIDENCE} 类与 {@code NORMAL} 类会在同一个断言上互相掩盖。</p>
 *
 * @param requireHit   是否要求命中（真＝必须有据；假＝必须确无据）
 * @param minChunks    最少命中 chunk 数（仅 {@code requireHit=true} 时有意义，非负）
 * @param documentIds  期望命中的文档标识（可空表；非空时逐项必须在语料在册集内）
 * @param chunkIds     期望命中的分块标识（可空表；{@code requireHit=true} 时必须全部落在实测命中集内）
 * @param queryTerms   匹配词（不可为空表；每项非空白）
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record EvalEvidenceSpec(boolean requireHit,
                               int minChunks,
                               List<String> documentIds,
                               List<String> chunkIds,
                               List<String> queryTerms) {

    /** 本轴字段位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 5;

    public EvalEvidenceSpec {
        documentIds = documentIds == null ? List.of() : List.copyOf(documentIds);
        chunkIds = chunkIds == null ? List.of() : List.copyOf(chunkIds);
        queryTerms = queryTerms == null ? List.of() : List.copyOf(queryTerms);
        if (minChunks < 0) {
            throw new IllegalArgumentException("WF_EVAL_EVIDENCE_MIN_NEGATIVE: minChunks=" + minChunks);
        }
        if (queryTerms.isEmpty()) {
            throw new IllegalArgumentException("WF_EVAL_EVIDENCE_TERMS_ABSENT: 证据轴必须给出匹配词");
        }
        for (String term : queryTerms) {
            if (term == null || term.isBlank()) {
                throw new IllegalArgumentException("WF_EVAL_EVIDENCE_TERM_BLANK: 匹配词不可为空白");
            }
        }
        if (requireHit && minChunks == 0) {
            // "要求命中却允许 0 条"＝把硬断言洗成恒真，禁。
            throw new IllegalArgumentException("WF_EVAL_EVIDENCE_HIT_WITHOUT_FLOOR: requireHit=true 时 minChunks 必须 >= 1");
        }
        if (!requireHit && (!documentIds.isEmpty() || !chunkIds.isEmpty() || minChunks > 0)) {
            // 反向轴若同时携带"期望命中标识"，则正反两向会在同一例里自相矛盾。
            throw new IllegalArgumentException("WF_EVAL_EVIDENCE_NEGATIVE_WITH_TARGETS: requireHit=false 时"
                    + "不得声明 documentIds/chunkIds/minChunks（实 minChunks=" + minChunks + "）");
        }
        for (String id : documentIds) {
            Objects.requireNonNull(id, "documentIds 项不可为 null");
        }
        for (String id : chunkIds) {
            Objects.requireNonNull(id, "chunkIds 项不可为 null");
        }
    }

    /**
     * 在语料索引上现算命中分块集（纯函数，零模型零网络）。
     *
     * @param corpus 语料视图（由 {@link EvalCorpus#fromClasspath()} 装载，单源）
     * @return 命中的 chunkId 升序表（恒非 null）
     */
    public List<String> matchedChunks(EvalCorpus corpus) {
        Objects.requireNonNull(corpus, "corpus");
        List<String> hits = new ArrayList<>();
        for (EvalCorpus.Entry entry : corpus.chunks()) {
            String haystack = entry.haystack();
            boolean all = true;
            for (String term : queryTerms) {
                if (!haystack.contains(term)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                hits.add(entry.chunkId());
            }
        }
        Collections.sort(hits);
        return List.copyOf(hits);
    }

    /** 声明的文档标识是否都真实存在于语料（防止"评一个不存在的文档"这种假断言）。 */
    public List<String> undeclaredDocuments(EvalCorpus corpus) {
        List<String> missing = new ArrayList<>();
        for (String id : documentIds) {
            if (!corpus.containsDocument(id)) {
                missing.add(id);
            }
        }
        return List.copyOf(missing);
    }

    /** 声明的分块标识是否都真实存在于语料。 */
    public List<String> undeclaredChunks(EvalCorpus corpus) {
        List<String> missing = new ArrayList<>();
        for (String id : chunkIds) {
            if (!corpus.containsChunk(id)) {
                missing.add(id);
            }
        }
        return List.copyOf(missing);
    }
}
