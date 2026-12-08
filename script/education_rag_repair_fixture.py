"""仅补齐已核对的知识库1联调教材向量；不修改原文、已有引用或模型配置。

需MYSQL_PWD、EDU_SCAN_CREATE_TEST_DATA=1、EDU_TEST_PASSWORD（a2index测试账号密码）。
用真实权限接口修复并对比原文SHA-256及已有引用；全量记录保留。
"""
import json
import os

import education_scan_live_test as api
from education_agent_v2_demo_seed import mysql


def main():
    assert "MYSQL_PWD" in os.environ
    name = "a2index"
    knowledge = api.ok("/ai/knowledge/get?id=1", name=name)
    assert knowledge["name"] == "RAG联调样例（可删除）" and knowledge["embeddingModelId"] == 4, "目标并非已核对的联调资料，停止"
    path = "/ai/education-agent-v2/knowledge-index"
    before = api.ok(path + "/coverage?knowledgeId=1", name=name)
    assert before["enabledSegments"] <= 30 and before["missingSegments"] <= 20, "夹具规模变化，需要重新核对范围"
    content_query = "SELECT id,document_id,status,SHA2(content,256) FROM ai_knowledge_segment WHERE knowledge_id=1 AND tenant_id=1 AND deleted=0 ORDER BY id;"
    original = mysql(content_query)
    references = mysql("SELECT id,vector_id FROM ai_knowledge_segment WHERE knowledge_id=1 AND tenant_id=1 AND deleted=0 AND vector_id <> '' ORDER BY id;")
    original_references = dict(row.split("\t") for row in references.splitlines())
    repairs = []
    for _ in range(4):
        result = api.ok(path + "/repair-missing", name=name, body={"knowledgeId": 1, "afterId": 0, "limit": 5})
        repairs.extend(result["items"])
        assert all(item["status"] == "INDEXED" for item in result["items"]), "批次未全部完成，保留已完成部分，不重建或重置"
        if result["coverage"]["missingSegments"] == 0:
            break
        assert result["items"], "没有处理进展，停止重试"
    after = api.ok(path + "/coverage?knowledgeId=1", name=name)
    assert after["missingSegments"] == 0
    assert mysql(content_query) == original, "原文/分段归属或状态发生变化，停止后续操作"
    new_references = dict(row.split("\t") for row in mysql(
        "SELECT id,vector_id FROM ai_knowledge_segment WHERE knowledge_id=1 AND tenant_id=1 AND deleted=0 AND vector_id <> '' ORDER BY id;").splitlines())
    assert all(new_references.get(key) == value for key, value in original_references.items()), "已有向量引用发生变化"
    print(json.dumps({"before": before, "after": after, "repairs": repairs,
                      "originalContentUnchanged": True, "existingReferencesUnchanged": True,
                      "retained": True}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
