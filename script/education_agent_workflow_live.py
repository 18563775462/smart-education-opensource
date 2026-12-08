"""Use synthetic fixtures to verify OCR, paper approval, and grading stream replay."""

import argparse
import json
import os
import sys
from decimal import Decimal
from pathlib import Path
from uuid import UUID, uuid4

import httpx

from acceptance_agent_v2 import PREFIX, chat_text, parse_sse, status_payloads, stream_completed

FIXTURE_PREFIX = "[Agent验收]"


class AcceptanceFailure(RuntimeError):
    pass


def require(condition, message):
    if not condition:
        raise AcceptanceFailure(message)


def api(client, method, path, **kwargs):
    response = client.request(method, path, **kwargs)
    require(response.status_code == 200, f"{method} {path} 返回 HTTP {response.status_code}")
    payload = response.json()
    if path.startswith("/admin-api/"):
        require(payload.get("code") == 0, f"{method} {path} 业务请求失败")
        return payload.get("data")
    return payload


def marked_fixture(client, path, id_field, identifier, name_field, *, container=None):
    item = api(client, "GET", "/admin-api" + path, params={id_field: identifier})
    if container and isinstance(item, dict):
        item = item.get(container)
    require(isinstance(item, dict) and str(item.get(name_field, "")).startswith(FIXTURE_PREFIX),
            "资源必须属于专用[Agent验收]测试数据")
    return item


def check_ocr(client, agent, fixtures, fixture_dir):
    modes = {"formula": False, "text": False}
    for case in fixtures:
        marked_fixture(
            client, "/education/whiteboard/get", "id", case["whiteboardId"], "title", container="whiteboard",
        )
        image = (fixture_dir / case["image"]).read_bytes()
        require(0 < len(image) <= 10 * 1024 * 1024 and image.startswith(b"\x89PNG\r\n\x1a\n"),
                "OCR 验收图片必须为 10MB 内的 PNG")
        attachment = api(client, "POST", "/admin-api/ai/education-agent-v2/attachment/upload",
                         files={"file": ("acceptance.png", image, "image/png")})
        request = {key: case[key] for key in ("whiteboardId", "pageNo", "elementIds", "targetAction")}
        result = api(client, "POST", agent + "/whiteboard/recognize-selection",
                     json={**request, "imageAttachmentId": attachment["id"]})
        require(result.get("action") == "HANDWRITING_RECOGNIZE" and case["expectedText"]
                and case["expectedText"] in result.get("recognizedText", "")
                and result.get("generatedSpec", {}).get("recognitionSource") in {"paddleocr-api", "vision-model"},
                "教师选区 OCR 返回内容与预期不符")
        formula = case["targetAction"] in {"MATH_FUNCTION_GRAPH", "PHYSICS_FORMULA_ANALYZE", "CHEMISTRY_EQUATION_ANALYZE"}
        modes["formula" if formula else "text"] = True
    require(all(modes.values()), "必须同时验收普通文字和公式选区")


def actions(client, conversation_id, message_id):
    return api(client, "GET", "/admin-api/ai/education-agent-v2/action/list",
               params={"conversationId": conversation_id, "messageId": message_id})


def check_paper(client, agent, fixture):
    exam_id = fixture["examId"]
    marked_fixture(client, "/education/exam/get", "id", exam_id, "name")
    formal_path = "/admin-api/education/assessment/paper/get"
    params = {"examId": exam_id}
    require(api(client, "GET", formal_path, params=params) is None, "出卷验收须使用尚无正式试卷的测试考试")
    response = client.post(agent + "/chat-stream", json={
        "message": fixture["message"], "requestId": f"paper-acceptance-{uuid4()}",
    })
    events = parse_sse(response.text)
    require(response.status_code == 200 and stream_completed(events), "真实模型组卷未正常完成")
    started = next(status for status in status_payloads(events) if status.get("assistantMessageId"))
    found = actions(client, started["conversationId"], started["assistantMessageId"])
    require(len(found) == 1 and found[0].get("actionType") == "SAVE_EXAM_PAPER"
            and found[0].get("actionStatus") == 0, "未生成唯一的待确认试卷草案")
    draft = found[0]
    preview = json.loads(draft["preview"]) if isinstance(draft["preview"], str) else draft["preview"]
    expected_score = Decimal(str(fixture["totalScore"]))
    preview_questions = preview["questions"]
    require(preview["examId"] == exam_id and preview.get("sections")
            and len(preview_questions) == preview["questionCount"] == fixture["questionCount"]
            and Decimal(str(preview["totalScore"])) == expected_score, "试卷草案题数、分值或考试不符")
    require(api(client, "GET", formal_path, params=params) is None, "教师确认前已出现正式试卷")
    receipt = api(client, "POST", agent + "/approvals", json={
        "actionId": draft["id"], "conversationId": started["conversationId"],
    })
    require(receipt.get("status") == "WAITING_APPROVAL", "试卷未进入待审批状态")
    approval = agent + f"/approvals/{UUID(receipt['approvalId'])}/resume"
    finished = api(client, "POST", approval, json={"approved": True})
    saved = api(client, "GET", formal_path, params=params)
    require(finished.get("status") == "CONFIRMED" and saved and finished.get("resultId") == saved["id"]
            and saved["examId"] == exam_id and Decimal(str(saved["totalScore"])) == expected_score,
            "试卷确认后的回执与正式试卷不一致")
    questions = saved["questions"]
    require(saved.get("blueprintJson") and len(questions) == fixture["questionCount"]
            and all(row.get("snapshotStatus") == "CAPTURED" and row.get("stem") for row in questions)
            and {row["questionNo"]: Decimal(str(row["score"])) for row in questions}
            == {row["questionNo"]: Decimal(str(row["score"])) for row in preview_questions},
            "正式卷题号、分值或题目快照未通过核对")
    repeated = api(client, "POST", approval, json={"approved": True})
    require(repeated.get("resultId") == saved["id"] and repeated.get("status") == "CONFIRMED",
            "重复确认未返回同一正式试卷")


def first_sse_frame(response):
    lines = []
    for line in response.iter_lines():
        if not line and lines:
            block = "\n".join(lines)
            frames = parse_sse(block)
            if frames:
                cursor = next((line[3:].strip() for line in lines if line.startswith("id:")), "")
                return cursor, frames
            lines.clear()
        elif line:
            lines.append(line)
    raise AcceptanceFailure("批改连接未返回首个 SSE 事件")


def check_grading(client, agent, fixture):
    task_id = fixture["scanTaskId"]
    task_path = "/admin-api/education/scan-task/get"
    task = api(client, "GET", task_path, params={"id": task_id})
    marked_fixture(client, "/education/exam/get", "id", task["examId"], "name")
    require(task.get("state") == "DRAFT", "批改验收须使用独立的合成扫描草稿")
    basis = api(client, "GET", "/admin-api/education/scan-task/grading-context", params={"id": task_id})
    require(basis.get("snapshotStatus") == "CAPTURED" and basis.get("examId") == task["examId"],
            "合成扫描草稿未绑定可信的试卷快照")
    student = task["draft"]["studentId"]
    records_path = "/admin-api/education/assessment/question-record/list"
    params = {"examId": task["examId"], "studentId": student}
    before = api(client, "GET", records_path, params=params)
    with client.stream("POST", agent + "/chat-stream", json={
        "message": fixture["message"], "taskType": "EXAM_GRADING", "scanTaskId": task_id,
        "requestId": f"grading-acceptance-{uuid4()}", "resumeOnDisconnect": True,
    }) as original:
        require(original.status_code == 200, "启动批改流失败")
        cursor, frames = first_sse_frame(original)
        status = next(iter(status_payloads(frames)), {})
        require(cursor.isdecimal() and status.get("assistantMessageId")
                and status.get("disconnectGraceSeconds", 0) > 0, "批改流未启用按游标续传")
    replay = client.get(agent + "/chat-stream/replay", params={
        "conversationId": status["conversationId"], "assistantMessageId": status["assistantMessageId"],
    }, headers={"Last-Event-ID": cursor})
    events = parse_sse(replay.text)
    require(replay.status_code == 200 and stream_completed(events)
            and fixture["expectedText"] and fixture["expectedText"] in chat_text(events),
            "断开后的批改流未恢复到包含预期内容的最终结果")
    require(api(client, "GET", records_path, params=params) == before
            and api(client, "GET", task_path, params={"id": task_id}) == task
            and not actions(client, status["conversationId"], status["assistantMessageId"]),
            "仅请求判卷建议时出现了成绩或草案改动")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--fixture", type=Path, required=True)
    parser.add_argument("--tenant-id", type=int, required=True)
    parser.add_argument("--agent-prefix", default="/agent-v2-api")
    args = parser.parse_args()
    token = os.environ.get("EDU_AGENT_ACCEPTANCE_TOKEN")
    if not token:
        parser.error("需要专用教师账号的 EDU_AGENT_ACCEPTANCE_TOKEN")
    fixture = json.loads(args.fixture.read_text(encoding="utf-8"))
    agent = args.agent_prefix.rstrip("/") + PREFIX
    headers = {"Authorization": f"Bearer {token}", "tenant-id": str(args.tenant_id)}
    probes = (
        ("whiteboard_ocr", lambda client: check_ocr(client, agent, fixture["whiteboards"], args.fixture.parent)),
        ("grading_replay", lambda client: check_grading(client, agent, fixture["grading"])),
        ("paper_approval", lambda client: check_paper(client, agent, fixture["paper"])),
    )
    failed = False
    with httpx.Client(base_url=args.base_url.rstrip("/"), headers=headers, timeout=120, trust_env=False) as client:
        for name, probe in probes:
            try:
                probe(client)
            except Exception as exc:
                failed = True
                detail = str(exc).replace(token, "***") if isinstance(exc, AcceptanceFailure) else type(exc).__name__
                print(f"FAIL {name} {detail}", flush=True)
            else:
                print(f"PASS {name}", flush=True)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
