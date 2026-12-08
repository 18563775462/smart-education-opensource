"""真实授权检索的小样本质量基线；只读，不创建/修改资料，不调用对话模型。

EDU_SCAN_CREATE_TEST_DATA=1 仅兼容共享登录夹具；本脚本没有写接口。
EDU_TEST_PASSWORD=<既有测试密码> python3 script/education_rag_quality_eval.py
默认账号 demo_teacher，可由 EDU_RAG_ACCOUNT 覆盖。embedding 使用知识库已有配置。
输出 JSON 包含原始排名、降级、延迟和指标；低质量如实记录，不靠删除失败问题提高成绩。
"""
import json
import math
import os
import statistics
import time
from pathlib import Path
from urllib.parse import urlencode


def document_metrics(hits, expected, top_n=5):
    """在返回的 TopN 分段内按首次出现去重文档，再计算二元文档相关性指标。"""
    ranked = list(dict.fromkeys(row["documentId"] for row in hits[:top_n]))
    relevant = set(expected)
    if not relevant:
        raise ValueError("评测条目必须人工指定至少一个相关文档")
    matches = [index for index, doc in enumerate(ranked, 1) if doc in relevant]
    dcg = sum(1 / math.log2(index + 1) for index in matches)
    ideal = sum(1 / math.log2(index + 1) for index in range(1, min(len(relevant), top_n) + 1))
    return {
        "rankedDocumentIds": ranked,
        "recall": len(matches) / len(relevant),
        "reciprocalRank": 1 / matches[0] if matches else 0,
        "ndcg": dcg / ideal if ideal else 0,
    }


def main():
    import education_scan_live_test as api
    fixture = json.loads((Path(__file__).parent / "fixtures/education_rag_baseline.json").read_text())
    cases = []
    for case in fixture["cases"]:
        started = time.perf_counter()
        try:
            params = urlencode({"query": case["query"], "topK": fixture["topK"], "topN": fixture["topN"],
                                "materialType": "TEXTBOOK", "strictSemantic": "true"})
            report = api.ok("/ai/education-agent-v2/read-tool/school-knowledge-report?" + params,
                            name=os.environ.get("EDU_RAG_ACCOUNT", "demo_teacher"))
            hits = report["hits"]
            if os.environ.get("EDU_RAG_REQUIRE_RERANK") == "1":
                assert report["diagnostics"]["rerankStatus"] == "APPLIED", "未使用真实重排，不能算重排质量验收"
                assert all(row["reranked"] for row in hits), "证据未标记重排"
            # 夹具只标注联调样例。对真实资料混入不能默认为已有标注有效。
            assert all(row["documentName"].startswith("[白板联调]") for row in hits), "返回非基线文档，需重新审查标注"
            cases.append({**case, **document_metrics(hits, case["expectedDocumentIds"], fixture["topN"]),
                          "latencyMs": round((time.perf_counter() - started) * 1000),
                          "segmentIds": [row["segmentId"] for row in hits],
                          "retrievalModes": [row["retrievalMode"] for row in hits],
                          "diagnostics": report["diagnostics"]})
        except Exception as error:
            # 不输出可能包含凭据/正文的供应商错误，失败仍计入分母。
            cases.append({**case, "errorType": type(error).__name__, "recall": 0,
                          "reciprocalRank": 0, "ndcg": 0})
    print(json.dumps({"description": fixture["description"], "topK": fixture["topK"], "topN": fixture["topN"],
                      "metricScope": "文档去重排名，限返回的TopN分段；不是候选TopK召回率，也不是答案事实正确率",
                      "caseCount": len(cases), "failedRequests": sum("errorType" in row for row in cases),
                      "degradedRequests": sum(row.get("diagnostics", {}).get("degraded", False) for row in cases),
                      "meanRecall": statistics.mean(row["recall"] for row in cases),
                      "mrr": statistics.mean(row["reciprocalRank"] for row in cases),
                      "meanNdcg": statistics.mean(row["ndcg"] for row in cases), "cases": cases},
                     ensure_ascii=False, indent=2))
    if any("errorType" in row for row in cases):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
