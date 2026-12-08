"""本机 Agent V2 PostgreSQL 检查点两阶段回归，不调用真实模型、不确认业务写入。

准备（输出只含安全JSON元数据，由调用方保存）：
  EDU_SCAN_CREATE_TEST_DATA=1 EDU_TEST_PASSWORD='<a2测试密码>' \
    python3 script/education_checkpoint_restore_live.py prepare > /tmp/checkpoint-prepare.json

调用方真实重启 Agent V2 后，恢复（重新登录，不复用准备阶段的令牌）：
  EDU_SCAN_CREATE_TEST_DATA=1 EDU_TEST_PASSWORD='<a2测试密码>' \
    python3 script/education_checkpoint_restore_live.py resume /tmp/checkpoint-prepare.json

仅创建保留的合成会话、学习计划草案和审批；恢复时拒绝跨账号/篡改租户，
由原账号拒绝审批以取消草案，绝不确认学习计划。脚本不重启服务、不访问PG、
不删除业务记录，不输出密码、访问令牌、检查点连接串或namespace密钥。
真实进程重启证据须由调用方另外记录，不能用本脚本的健康字段代替。
"""
import argparse
import json
import uuid
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import quote


OWNER = "a2mathe"
OTHER = "a2mathw"
TENANT = 1
STUDENT_ID = 992908
SUBJECT_ID = 992131


class CheckFailure(AssertionError):
    """Only fixed test labels are emitted; backend exception bodies are not echoed."""


def check(checks, label, condition):
    if not condition:
        raise CheckFailure(label)
    checks.append(label)


def plan_path(mark):
    return "/education/learning-intervention/plan/page?pageNo=1&pageSize=100&keyword=" + quote(mark)


def action_for(api, metadata):
    rows = api.ok(
        f"/ai/education-agent-v2/action/list?conversationId={metadata['conversationId']}", name=OWNER,
    )
    return next((row for row in rows if row.get("id") == metadata["actionId"]), None)


def require_persistence(api, v2, checks):
    health = v2(OWNER, "/health")
    check(checks, "V2已启用持久检查点和有效namespace密钥",
          health.get("status") == "UP" and health.get("checkpointPersistent") is True
          and health.get("secretConfigured") is True)
    identity = api.ok("/ai/education-agent-v2/identity", name=OWNER)
    user_id = identity.get("userId")
    check(checks, "后端返回可信稳定用户编号",
          type(user_id) is int and user_id > 0 and identity.get("audience") == "STAFF")
    return user_id


def prepare(api, v2, start_session, metadata, checks):
    # Each phase is a separate process; deliberately discard even an imported harness's cache.
    api.SESSIONS.clear()
    user_id = require_persistence(api, v2, checks)
    mark = "[Checkpoint回归]学习计划-" + uuid.uuid4().hex[:12]
    metadata.update(schemaVersion=1, owner=OWNER, tenantId=TENANT, ownerUserId=user_id,
                    mark=mark, createdAtUtc=datetime.now(timezone.utc).isoformat(),
                    authTokensPersisted=False)
    context = start_session(OWNER, mark + "；检查点准备，不调用模型、不确认计划")
    metadata.update(conversationId=context["conversationId"],
                    assistantMessageId=context["assistantMessageId"], userMessageId=context["userMessageId"])
    today = date.today()
    arguments = {
        "studentId": STUDENT_ID, "targetSubjectId": SUBJECT_ID, "planTitle": mark,
        "planContent": "合成检查点恢复测试；仅保留待确认草案，恢复后取消，不创建正式计划。",
        "startDate": today.isoformat(), "endDate": (today + timedelta(days=6)).isoformat(),
        "items": [{"itemTitle": "整理数学课堂笔记", "expectedCount": 3},
                  {"itemTitle": "完成基础练习并自检", "expectedCount": 5}],
    }
    created = v2(OWNER, "/tools/invoke", {
        "toolCode": "education_propose_learning_plan_create",
        "conversationId": context["conversationId"], "messageId": context["assistantMessageId"],
        "arguments": arguments,
    })
    draft = created.get("data", {}).get("data", {})
    action_id = draft.get("id")
    check(checks, "V2创建学习计划待确认草案", type(action_id) is int and action_id > 0)
    metadata["actionId"] = action_id
    preview = json.loads(draft["preview"]) if isinstance(draft.get("preview"), str) else draft.get("preview", {})
    check(checks, "草案学生学科标题和任务准确",
          draft.get("actionType") == "CREATE_LEARNING_PLAN" and preview.get("studentId") == STUDENT_ID
          and preview.get("targetSubjectId") == SUBJECT_ID and preview.get("planTitle") == mark
          and len(preview.get("items", [])) == 2)
    check(checks, "准备前没有同标记正式计划", api.ok(plan_path(mark), name=OWNER)["total"] == 0)
    approval = v2(OWNER, "/approvals", {"actionId": action_id, "conversationId": context["conversationId"]})
    check(checks, "审批图进入WAITING_APPROVAL且暂停点绑定本草案",
          approval.get("status") == "WAITING_APPROVAL"
          and approval.get("interrupt", {}).get("actionId") == action_id)
    approval_id = approval.get("approvalId")
    check(checks, "审批编号为合法UUID", isinstance(approval_id, str)
          and str(uuid.UUID(approval_id)) == approval_id)
    metadata["approvalId"] = approval_id
    action = action_for(api, metadata)
    check(checks, "准备结束草案仍待确认且没有正式计划",
          action is not None and action.get("actionStatus") == 0
          and api.ok(plan_path(mark), name=OWNER)["total"] == 0)
    metadata["phase"] = "PREPARED_WAITING_FOR_EXTERNAL_RESTART"


def read_metadata(path):
    source = Path(path)
    if source.stat().st_size > 32_768:
        raise CheckFailure("准备元数据文件超出大小限制")
    value = json.loads(source.read_text(encoding="utf-8"))
    if not isinstance(value, dict) or value.get("schemaVersion") != 1 or value.get("owner") != OWNER:
        raise CheckFailure("准备元数据版本或账号不匹配")
    if value.get("phase") != "PREPARED_WAITING_FOR_EXTERNAL_RESTART" or value.get("tenantId") != TENANT:
        raise CheckFailure("准备元数据状态或租户不匹配")
    numeric = ("ownerUserId", "conversationId", "assistantMessageId", "userMessageId", "actionId")
    if any(type(value.get(name)) is not int or value[name] <= 0 for name in numeric):
        raise CheckFailure("准备元数据业务编号无效")
    approval_id = value.get("approvalId")
    if not isinstance(approval_id, str) or str(uuid.UUID(approval_id)) != approval_id:
        raise CheckFailure("准备元数据审批编号无效")
    mark = value.get("mark")
    if not isinstance(mark, str) or not mark.startswith("[Checkpoint回归]学习计划-") or len(mark) > 100:
        raise CheckFailure("准备元数据测试标记无效")
    # Read only known metadata keys; never replay arbitrary request fields from the file.
    return {name: value[name] for name in (*numeric, "approvalId", "mark", "tenantId", "owner", "schemaVersion")}


def resume(api, v2, path, metadata, checks):
    metadata.update(read_metadata(path))
    api.SESSIONS.clear()
    user_id = require_persistence(api, v2, checks)
    check(checks, "重新登录仍为准备阶段的同一真实用户", user_id == metadata["ownerUserId"])
    # Prove the token issuer actually rotates this login's credential without persisting
    # either credential or its digest in the cross-process metadata file.
    previous_login_token = api.SESSIONS.pop((OWNER, TENANT))
    refreshed_identity = api.ok("/ai/education-agent-v2/identity", name=OWNER)
    check(checks, "恢复使用重新签发的不同令牌且稳定用户编号不变",
          api.SESSIONS[(OWNER, TENANT)] != previous_login_token
          and refreshed_identity.get("userId") == metadata["ownerUserId"])
    del previous_login_token
    route = f"/approvals/{metadata['approvalId']}/resume"
    decision = {"approved": False, "reason": "合成PG恢复回归：拒绝审批并保留已取消草案，不创建正式计划。"}
    denied = v2(OTHER, route, decision)
    check(checks, "其他教师不能恢复本人的审批", denied.get("code") == 404)
    denied = v2(OWNER, route, decision, header_tenant=122)
    check(checks, "篡改租户不能恢复审批", denied.get("code") == 403)
    action = action_for(api, metadata)
    check(checks, "越权尝试没有提前处理草案", action is not None and action.get("actionStatus") == 0)
    check(checks, "恢复前没有正式计划", api.ok(plan_path(metadata["mark"]), name=OWNER)["total"] == 0)
    result = v2(OWNER, route, decision)
    check(checks, "原账号新登录可恢复持久审批并拒绝执行",
          result.get("approvalId") == metadata["approvalId"] and result.get("status") == "CANCELLED"
          and result.get("resultId") is None)
    action = action_for(api, metadata)
    check(checks, "Java草案已取消并保留", action is not None and action.get("actionStatus") == 3)
    repeated = v2(OWNER, route, decision)
    check(checks, "重复恢复取得同一已取消回执", repeated == result)
    check(checks, "取消与重复恢复均没有创建正式计划",
          api.ok(plan_path(metadata["mark"]), name=OWNER)["total"] == 0)
    metadata.update(phase="RESUMED_AND_CANCELLED", authTokensPersisted=False, formalPlanWrites=0,
                    externalProcessRestartEvidenceRequired=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="mode", required=True)
    subparsers.add_parser("prepare", help="创建保留草案和暂停审批，输出JSON元数据")
    resumed = subparsers.add_parser("resume", help="重启V2后，以新登录恢复并取消准备阶段的审批")
    resumed.add_argument("metadata_file", help="prepare阶段输出的JSON元数据文件")
    arguments = parser.parse_args()
    # Lazy imports let --help work without credentials; the shared harness enforces localhost/consent.
    import education_scan_live_test as api
    from education_agent_v2_demo_verify import v2
    from education_agent_v2_plan_write_regression import session

    metadata = {}
    checks = []
    try:
        if arguments.mode == "prepare":
            prepare(api, v2, session, metadata, checks)
        else:
            resume(api, v2, arguments.metadata_file, metadata, checks)
    except Exception as error:
        print(json.dumps({"phase": "FAILED", "mode": arguments.mode, "retainedIds": metadata,
                          "passed": checks, "errorType": type(error).__name__,
                          "failure": str(error) if isinstance(error, CheckFailure)
                          else "接口或元数据校验未完成；已创建的测试记录保留，未自动确认业务操作。"},
                         ensure_ascii=False, indent=2))
        raise SystemExit(1) from None
    print(json.dumps({**metadata, "passedCount": len(checks), "passed": checks, "retained": True},
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
