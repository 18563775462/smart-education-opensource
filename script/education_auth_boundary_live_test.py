"""本机真实令牌边界回归；只读，不输出任何令牌或个人档案。"""
import json
import urllib.error
import urllib.request

import education_scan_live_test as api


def request_with_token(token=None):
    headers = {"tenant-id":"1"}
    if token is not None:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(api.BASE + "/ai/education-agent-v2/identity", headers=headers)
    try:
        with api.HTTP.open(request, timeout=10) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        return {"code":error.code}


def main():
    identity = api.ok("/ai/education-agent-v2/identity", name="a2mathe")
    api.check("真实教师令牌返回本人稳定身份", identity.get("userId") == 201006)
    for label, token in [("开发模拟令牌", "test201006"), ("任意伪造令牌", "invalid-" + "x" * 32), ("缺失令牌", None)]:
        result = request_with_token(token)
        api.check(label + "被拒绝", result.get("code") in {401,403} and not result.get("data"))
    api.check("真实令牌篡改租户头仍被拒绝", api.call(
        "/ai/education-agent-v2/identity", name="a2mathe", header_tenant=122).get("code") == 403)
    api.check("错误认证尝试不破坏合法会话", api.ok(
        "/ai/education-agent-v2/identity", name="a2mathe").get("userId") == 201006)
    print(json.dumps({"passedCount":len(api.RESULTS),"passed":api.RESULTS,"writes":0},ensure_ascii=False,indent=2))


if __name__ == "__main__":
    main()
