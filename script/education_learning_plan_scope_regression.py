"""Create and retain one synthetic plan; exercise subject/class write restrictions."""
import uuid
import education_scan_live_test as api


def main():
    payload = {"studentId": 992908, "targetSubjectId": 992131, "planType": 1,
               "planTitle": "[Agent回归]数学计划校验-" + uuid.uuid4().hex[:8],
               "planContent": "合成学习计划，测试后保留。不是模型生成。",
               "items": [{"itemType": 1, "itemTitle": "回顾数学例题", "expectedCount": 2, "completedCount": 0}]}
    path = "/education/learning-intervention/plan/save"
    plan_id = api.ok(path, name="a2mathe", body=payload)
    print("PASS 本人任教班级和数学计划保存", plan_id, flush=True)
    for name, changed in [("a2englishe", payload), ("a2mathw", payload),
                          ("a2mathe", {**payload, "targetSubjectId": 992133}),
                          ("a2mathe", {**payload, "studentId": 992914})]:
        result = api.call(path, name=name, body=changed)
        assert result.get("code") in {403, 1060000010, 1060000007}, result.get("code")
        print("PASS 跨学科/班级保存被拒绝", name, flush=True)
    result = api.call(path, name="a2englishe", body={**payload, "id": plan_id, "targetSubjectId": 992133})
    assert result.get("code") in {403, 1060000010, 1060000054}, result.get("code")
    print("PASS 英语教师不能接管数学计划", flush=True)
    retained = api.ok(f"/education/learning-intervention/plan/get?id={plan_id}", name="a2mathe")
    assert retained["targetSubjectId"] == 992131 and retained["studentId"] == 992908
    print("PASS 原计划未被越权改动", {"planId": plan_id, "retained": True}, flush=True)


if __name__ == "__main__":
    main()
