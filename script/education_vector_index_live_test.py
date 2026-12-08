"""本机真实向量修复回归：新建合成资料与窄权限维护账号，全部保留。

需 MYSQL_PWD、EDU_SCAN_CREATE_TEST_DATA=1、EDU_TEST_PASSWORD=123456、
EDU_INDEX_PASSWORD（与已有a2admin测试账号相同）。不打印密码/hash/token。
"""
import json
import os
import subprocess
import uuid
from concurrent.futures import ThreadPoolExecutor

import education_scan_live_test as api
from education_agent_v2_demo_seed import mysql, literal

PREFIX = "/ai/education-agent-v2/knowledge-index"
IDS = {}
MARK = "[向量修复验收]" + uuid.uuid4().hex[:12]


def seed_maintainer():
    existing = mysql("SELECT COUNT(*) FROM system_users WHERE username='a2index' AND tenant_id=1 AND deleted=0;")
    if existing == "0":
        assert mysql("SELECT COUNT(*) FROM system_users WHERE username='a2admin' AND tenant_id=1 AND deleted=0;") == "1"
        result = mysql("""
            START TRANSACTION;
            INSERT INTO system_role(name,code,sort,data_scope,data_scope_dept_ids,status,type,remark,tenant_id)
            VALUES('[合成测试]知识索引维护','agentv2_demo_indexmaint',90,5,'',0,2,'窄权限索引验收账号，保留',1);
            SET @r=LAST_INSERT_ID();
            INSERT INTO system_users(username,password,nickname,post_ids,status,remark,tenant_id)
            SELECT 'a2index',password,'合成索引维护员','',0,'仅本机验收，保留',1
            FROM system_users WHERE username='a2admin' AND tenant_id=1 AND deleted=0;
            SET @u=LAST_INSERT_ID();
            INSERT INTO system_user_role(user_id,role_id,tenant_id) VALUES(@u,@r,1);
            INSERT INTO edu_role_data_scope(role_id,scope_type,tenant_id) VALUES(@r,1,1);
            INSERT INTO system_role_menu(role_id,menu_id,tenant_id)
            SELECT @r,id,1 FROM system_menu WHERE permission IN ('ai:knowledge:query','ai:knowledge:update','edu:agent:use') AND deleted=0 AND status=0;
            COMMIT;
            SELECT @u,@r;
        """)
        IDS["maintainerUserId"], IDS["maintainerRoleId"] = map(int, result.split("\t"))
    else:
        assert existing == "1"
        result = mysql("SELECT u.id,r.id FROM system_users u JOIN system_user_role ur ON ur.user_id=u.id "
                       "JOIN system_role r ON r.id=ur.role_id WHERE u.username='a2index' AND u.tenant_id=1 "
                       "AND r.code='agentv2_demo_indexmaint' AND u.deleted=0 AND ur.deleted=0 AND r.deleted=0;")
        IDS["maintainerUserId"], IDS["maintainerRoleId"] = map(int, result.split("\t"))
    # 补齐已核对的知识库/Agent路由祖先，只加无业务permission的页面节点，避免账号只有按钮却没有入口。
    mysql(f"INSERT INTO system_role_menu(role_id,menu_id,tenant_id) "
          f"SELECT {IDS['maintainerRoleId']},m.id,1 FROM system_menu m "
          "WHERE m.id IN (2915,2758,30000) AND m.permission='' AND m.deleted=0 AND m.status=0 "
          f"AND NOT EXISTS (SELECT 1 FROM system_role_menu r WHERE r.role_id={IDS['maintainerRoleId']} "
          "AND r.menu_id=m.id AND r.tenant_id=1 AND r.deleted=0);")
    menus = mysql(f"SELECT menu_id FROM system_role_menu WHERE role_id={IDS['maintainerRoleId']} AND tenant_id=1 AND deleted=0;").splitlines()
    keys = ["menu_role_ids:1:" + value for value in menus if value.isdigit()]
    assert keys, "未获得预期菜单权限，不执行修复"
    subprocess.run(["redis-cli", "-h", "127.0.0.1", "-n", "0", "UNLINK", *keys], capture_output=True, check=True)
    api.PASSWORD = os.environ["EDU_INDEX_PASSWORD"]
    info = api.ok("/system/auth/get-permission-info", name="a2index")
    assert {permission for permission in info.get("permissions", []) if permission} == {
        "ai:knowledge:query", "ai:knowledge:update", "edu:agent:use"}, "维护测试角色权限发生变化，停止"
    def components(rows):
        return [value for row in rows for value in
                ([row.get("component")] + components(row.get("children") or [])) if value]
    assert "ai/knowledge/knowledge/index" in components(info.get("menus", [])), "维护测试账号缺少知识库入口"
    # 后续其他既有角色使用原隔离测试密码；维护员已登录，不再读取PASSWORD。
    api.PASSWORD = os.environ["EDU_TEST_PASSWORD"]


def main():
    assert "MYSQL_PWD" in os.environ
    seed_maintainer()
    result = mysql(f"""
        START TRANSACTION;
        INSERT INTO ai_knowledge(name,embedding_model_id,embedding_model,status,tenant_id)
        VALUES ({literal(MARK)},4,'bge-m3',0,1);
        SET @k=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_document(knowledge_id,name,content,scope_type,class_ids,material_type,status,tenant_id)
        VALUES (@k,{literal(MARK)},'合成向量修复资料',2,'992121','VECTOR_REPAIR_TEST',0,1);
        SET @d=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,vector_id,status,tenant_id)
        VALUES (@k,@d,'合成实验规则：先检查电源，再连接导线。','',0,1);
        SET @s=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,vector_id,status,tenant_id)
        VALUES (@k,@d,'停用的合成资料，不应向量化。','',1,1);
        INSERT INTO ai_knowledge(name,embedding_model_id,embedding_model,status,tenant_id)
        VALUES ({literal(MARK + '无模型')},0,'invalid-test-model',0,1);
        SET @bad=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_document(knowledge_id,name,content,scope_type,class_ids,status,tenant_id)
        VALUES(@bad,{literal(MARK + '失败资料')},'合成内容',2,'992121',0,1);
        SET @bd=LAST_INSERT_ID();
        INSERT INTO ai_knowledge_segment(knowledge_id,document_id,content,vector_id,status,tenant_id)
        VALUES(@bad,@bd,'模型不可用时引用仍保持空','',0,1);
        INSERT INTO ai_knowledge(name,embedding_model_id,embedding_model,status,tenant_id)
        VALUES({literal(MARK + '其他租户')},0,'invalid-test-model',0,122);
        SET @foreign=LAST_INSERT_ID();
        COMMIT;
        SELECT @k,@d,@s,@bad,@foreign;
    """)
    knowledge, document, segment, bad, foreign = map(int, result.split("\t"))
    IDS.update(knowledgeId=knowledge, documentId=document, segmentId=segment, badKnowledgeId=bad, foreignKnowledgeId=foreign)
    def coverage(k=knowledge):
        return api.ok(f"{PREFIX}/coverage?knowledgeId={k}", name="a2index")
    body = {"knowledgeId": knowledge, "afterId": 0, "limit": 1}
    api.check("仅统计启用分段", coverage()["enabledSegments"] == 1 and coverage()["missingSegments"] == 1)
    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda _: api.ok(PREFIX + "/repair-missing", name="a2index", body=body), range(2)))
    items = [item for result in results for item in result["items"]]
    api.check("并发补齐只挂接一次", sum(item["status"] == "INDEXED" for item in items) == 1
              and all(item["status"] in {"INDEXED", "SKIPPED_CHANGED"} for item in items))
    api.check("真实向量写入后覆盖率完整", coverage()["missingSegments"] == 0 and coverage()["referencedSegments"] == 1)
    api.check("重复调用无重复写入", not api.ok(PREFIX + "/repair-missing", name="a2index", body=body)["items"])
    api.check("原文和停用分段未被修改", mysql(f"SELECT COUNT(*) FROM ai_knowledge_segment WHERE document_id={document} AND tenant_id=1 AND deleted=0;") == "2"
              and mysql(f"SELECT content FROM ai_knowledge_segment WHERE id={segment} AND tenant_id=1;") == "合成实验规则：先检查电源，再连接导线。")
    failed = api.call(PREFIX + "/repair-missing", name="a2index", body={**body, "knowledgeId": bad})
    api.check("模型失败不伪造完成", failed.get("code") == 503 and coverage(bad)["missingSegments"] == 1)
    for role in ["demo_teacher", "demo_student", "demo_parent"]:
        api.check(role + "不能维护索引", api.call(PREFIX + "/repair-missing", name=role, body=body).get("code") == 403)
    api.check("跨租户ID不返回覆盖统计", api.call(f"{PREFIX}/coverage?knowledgeId={foreign}", name="a2index").get("code") == 1040009000)
    api.check("篡改租户头拒绝", api.call(PREFIX + "/repair-missing", name="a2index", body=body, header_tenant=122).get("code") == 403)
    api.check("越界批量拒绝", api.call(PREFIX + "/repair-missing", name="a2index", body={**body, "limit": 100}).get("code") == 400)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"retainedIds": IDS, "passed": api.RESULTS, "failure": str(error)}, ensure_ascii=False, indent=2))
        raise SystemExit(1)
    finally:
        if IDS.get("badKnowledgeId"):
            # 故障注入资料保留但停用，避免污染正常账号的知识检索健康状态。
            mysql(f"UPDATE ai_knowledge SET status=1 WHERE id={IDS['badKnowledgeId']} AND tenant_id=1 AND embedding_model_id=0;")
    print(json.dumps({"retainedIds": IDS, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
