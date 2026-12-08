"""显式许可的本机 MySQL + HTTP 关键词检索测试。只修改本脚本新建的合成资料，全部保留。

需要 EDU_SCAN_CREATE_TEST_DATA=1、EDU_TEST_PASSWORD、MYSQL_PWD。
夹具特意不配置真实 embedding 模型（id=0），验证 BM25 独立召回，不调用外部模型。
"""
import json
import os
import subprocess
import sys
import uuid
from urllib.parse import urlencode

import education_scan_live_test as api

IDS = {}
MARK = "lexical" + uuid.uuid4().hex


def sql(statement):
    assert "MYSQL_PWD" in os.environ, "需要通过环境变量提供本机测试数据库凭据"
    result = subprocess.run(["mysql", "--host=127.0.0.1", "--user=root", "--database=ruoyi-vue-pro",
                             "--batch", "--skip-column-names"], input=statement, text=True, capture_output=True)
    if result.returncode:
        raise RuntimeError("本机合成资料 SQL 执行失败，未输出凭据或 SQL 正文")
    return result.stdout.strip()


def main():
    filler = ",".join("(@k,@d,'普通合成教材，无专有检索词',0,1)" for _ in range(500))
    result = sql(f"""
        START TRANSACTION;
        INSERT INTO ai_knowledge(name,description,embedding_model_id,embedding_model,tenant_id)
        VALUES ('[全量关键词验收]{MARK}','合成独立测试，保留',0,'lexical-test-only',1);
        SET @k=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_document(knowledge_id,name,content,scope_type,class_ids,material_type,tenant_id)
        VALUES (@k,'[合成教材]{MARK}','用于关键词索引验收',2,'992121','LEXICAL_TEST',1);
        SET @d=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,status,tenant_id)
        VALUES (@k,@d,'{MARK} firstsegment',0,1);
        SET @first=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,status,tenant_id) VALUES {filler};
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,status,tenant_id)
        VALUES (@k,@d,'{MARK} lastsegment 合成测试借阅规则：每次最多借阅3本教材，借期14天。',0,1);
        SET @last=LAST_INSERT_ID();
        COMMIT;
        SELECT @k,@d,@first,@last;
    """)
    knowledge, document, first, last = map(int, result.split("\t"))
    IDS.update(knowledgeId=knowledge, documentId=document, firstSegmentId=first, lastSegmentId=last, segmentCount=502,
               query=MARK)

    def report(query=MARK, name="demo_teacher", tenant=1):
        params = urlencode({"query": query, "materialType": "LEXICAL_TEST", "strictSemantic": "true", "topK": 20, "topN": 5})
        return api.ok("/ai/education-agent-v2/read-tool/school-knowledge-report?" + params, name=name, tenant=tenant)

    def search(query=MARK, name="demo_teacher", tenant=1):
        return report(query, name, tenant)["hits"]

    initial = report()
    hits = initial["hits"]
    api.check("缺少向量模型明确报告降级而非完整混合检索", initial["diagnostics"]["degraded"]
              and initial["diagnostics"]["vectorStatus"] == "UNAVAILABLE"
              and "VECTOR_RETRIEVAL_UNAVAILABLE" in initial["diagnostics"]["warnings"])
    legacy = api.ok("/ai/education-agent-v2/read-tool/school-knowledge?" + urlencode({
        "query": MARK, "materialType": "LEXICAL_TEST", "strictSemantic": "true", "topK": 20, "topN": 5}))
    api.check("原列表契约兼容且证据相同", {h["segmentId"] for h in legacy} == {h["segmentId"] for h in hits})
    api.check("跨500条分页首尾两个分段均命中", {h["segmentId"] for h in hits} == {first, last})
    api.check("独立关键词召回标记正确", all(h["retrievalMode"] == "BM25" and h["bm25Score"] > 0 for h in hits))
    api.check("跨班教师不能读取合成教材", not search(name="demo_math_teacher"))
    api.check("真实其他租户账号不能检索本租户内容", not search(name="educrosst1", tenant=122))
    api.check("学生本人班级可读取资料", {h["segmentId"] for h in search(name="demo_student")} == {first, last})
    sql(f"UPDATE ai_knowledge_segment SET status=1 WHERE id={first} AND document_id={document} AND tenant_id=1;")
    api.check("分段停用立即从关键词召回排除", {h["segmentId"] for h in search()} == {last})
    new_word = "revised" + uuid.uuid4().hex
    sql(f"UPDATE ai_knowledge_segment SET status=0,content='{new_word}' WHERE id={first} AND document_id={document} AND tenant_id=1;")
    api.check("编辑后旧词不再命中该段", {h["segmentId"] for h in search()} == {last})
    api.check("编辑后新词可以命中", {h["segmentId"] for h in search(new_word)} == {first})
    sql(f"UPDATE ai_knowledge_document SET status=1 WHERE id={document} AND knowledge_id={knowledge} AND tenant_id=1;")
    api.check("整份文档撤回不返回缓存内容", not search())
    sql(f"UPDATE ai_knowledge_document SET status=0,class_ids='992122' WHERE id={document} AND knowledge_id={knowledge} AND tenant_id=1;")
    api.check("权限范围调整后原教师不能检索", not search())
    sql(f"UPDATE ai_knowledge_document SET class_ids='992121' WHERE id={document} AND knowledge_id={knowledge} AND tenant_id=1;")
    api.check("合成资料恢复原授权且所有记录保留", {h["segmentId"] for h in search(new_word)} == {first})
    response = api.call("/ai/education-agent-v2/read-tool/school-knowledge-report?" + urlencode({"query": MARK}), header_tenant=122)
    api.check("篡改租户头拒绝", response.get("code") == 403)
    api.check("没有授权文档不泄露其他租户向量状态", report(name="educrosst1", tenant=122)["diagnostics"]["vectorStatus"] == "NOT_RUN")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"retainedIds": IDS, "passed": api.RESULTS, "failure": str(error)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"retainedIds": IDS, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
