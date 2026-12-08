import httpx
import pytest

from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.security.policy import RequestContext


@pytest.mark.asyncio
async def test_unconfigured_runtime_writes_fail_before_the_gateway_sends_a_request() -> None:
    def unexpected(_request):
        pytest.fail("Unconfigured write reached the Java backend")

    gateway = YudaoGateway("http://backend.test", transport=httpx.MockTransport(unexpected))
    try:
        with pytest.raises(YudaoGatewayError) as captured:
            await gateway.finish_chat_session(
                RequestContext("a" * 32, 1), conversation_id=1, assistant_message_id=2,
                content="synthetic result", segment_ids=[],
            )
        assert captured.value.status_code == 503
    finally:
        await gateway.close()


@pytest.mark.asyncio
async def test_business_authentication_error_keeps_401_status() -> None:
    async def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"code": 401, "data": None, "msg": "账号未登录"})

    gateway = YudaoGateway("http://backend.test")
    await gateway._client.aclose()
    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test", transport=httpx.MockTransport(handler)
    )
    try:
        with pytest.raises(YudaoGatewayError) as captured:
            await gateway.identity(RequestContext("a" * 32, 1))
        assert captured.value.status_code == 401
        assert str(captured.value) == "账号未登录"
    finally:
        await gateway.close()


@pytest.mark.asyncio
async def test_http_error_keeps_upstream_status() -> None:
    async def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(403, json={"msg": "无权访问"})

    gateway = YudaoGateway("http://backend.test")
    await gateway._client.aclose()
    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test", transport=httpx.MockTransport(handler)
    )
    try:
        with pytest.raises(YudaoGatewayError) as captured:
            await gateway.identity(RequestContext("a" * 32, 1))
        assert captured.value.status_code == 403
        assert str(captured.value) == "无权访问"
    finally:
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "code,status",
    [
        (1060000007, 403),
        (1060000010, 403),
        (1060000020, 403),
        (1040012000, 403),
        (1040012004, 403),
        (1040012001, 404),
        (1060000054, 404),
        (99999, 502),
    ],
)
async def test_known_domain_denials_are_not_reported_as_provider_failure(code, status) -> None:
    gateway = YudaoGateway("http://backend.test")
    await gateway._client.aclose()
    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test",
        transport=httpx.MockTransport(
            lambda request: httpx.Response(
                200, json={"code": code, "data": None, "msg": "业务拒绝"}
            )
        ),
    )
    try:
        with pytest.raises(YudaoGatewayError) as captured:
            await gateway.identity(RequestContext("a" * 32, 1))
        assert captured.value.status_code == status
    finally:
        await gateway.close()
