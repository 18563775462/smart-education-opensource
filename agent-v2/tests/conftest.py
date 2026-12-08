"""单元测试不从开发者.env继承真实数据库/服务密钥；真实恢复另用显式脚本验证。"""

import pytest


@pytest.fixture(autouse=True)
def isolate_local_persistence_configuration(monkeypatch):
    monkeypatch.setenv("AGENT_V2_CHECKPOINT_DATABASE_URL", "")
    monkeypatch.setenv("AGENT_V2_THREAD_NAMESPACE_SECRET_FILE", "")
    monkeypatch.setenv("AGENT_V2_RUNTIME_KEY_FILE", "")
    for name in (
        "PADDLEOCR_ACCESS_TOKEN",
        "TENCENT_SECRET_ID",
        "TENCENT_SECRET_KEY",
        "GRADING_WORKER_KEY",
    ):
        monkeypatch.setenv("AGENT_V2_" + name, "")
        monkeypatch.setenv("AGENT_V2_" + name + "_FILE", "")
    # 开发者 .env 会启用技能/规划/更多工具轮次；单元测试固定为确定性基线。
    monkeypatch.setenv("AGENT_V2_SKILLS_ENABLED", "false")
    monkeypatch.setenv("AGENT_V2_ADAPTIVE_PLANNING_ENABLED", "false")
    monkeypatch.setenv("AGENT_V2_MAX_TOOL_ROUNDS", "4")
    monkeypatch.setenv("AGENT_V2_CONTEXT_RECENT_TURNS", "500")
    monkeypatch.setenv("AGENT_V2_TOOL_RESULT_MAX_CHARS", "12000")
    monkeypatch.setenv("AGENT_V2_CONVERSATION_REWRITE_ENABLED", "true")
    monkeypatch.setenv("AGENT_V2_TOOL_FIRST_RETRY_ENABLED", "true")
