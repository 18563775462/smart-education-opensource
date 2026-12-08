import hashlib
import hmac
from dataclasses import dataclass, field

from education_agent_v2.domain import Audience, Identity
from education_agent_v2.turn_work import ModelCallBudget, TurnWork


class PolicyViolation(PermissionError):
    pass


@dataclass(frozen=True, slots=True)
class RequestContext:
    access_token: str = field(repr=False)
    tenant_id: int
    model_id: int | None = None
    attachment_ids: tuple[int, ...] = ()
    selected_student_id: int | None = None
    principal_user_id: int | None = None
    turn_work: TurnWork | None = field(default=None, repr=False, compare=False)
    model_budget: ModelCallBudget | None = field(default=None, repr=False, compare=False)
    principal_display_name: str | None = field(default=None, repr=False, compare=False)

    def __post_init__(self) -> None:
        if not self.access_token or len(self.access_token) < 16:
            raise PolicyViolation("缺少有效登录令牌")
        if self.tenant_id <= 0:
            raise PolicyViolation("租户编号无效")
        if self.model_id is not None and self.model_id <= 0:
            raise PolicyViolation("模型编号无效")
        if len(self.attachment_ids) > 5 or any(value <= 0 for value in self.attachment_ids):
            raise PolicyViolation("附件编号无效")
        if self.selected_student_id is not None and self.selected_student_id <= 0:
            raise PolicyViolation("当前选择的学生编号无效")
        if self.principal_user_id is not None and self.principal_user_id <= 0:
            raise PolicyViolation("登录账号编号无效")


def assert_agent_allowed(identity: Identity, agent_code: str) -> None:
    student_agents = {"student", "psychology", "knowledge", "file_vision"}
    parent_agents = {"parent", "psychology", "knowledge", "file_vision"}
    if identity.audience == Audience.STUDENT and agent_code not in student_agents:
        raise PolicyViolation("学生账号只能进入学生专属、知识库和文件视觉 Agent")
    if identity.audience == Audience.PARENT and agent_code not in parent_agents:
        raise PolicyViolation("家长账号只能进入家长专属、知识库和文件视觉 Agent")


def sanitized_headers(context: RequestContext) -> dict[str, str]:
    """令牌只进入服务端 HTTP Header，不进入提示词或图状态的公开事件。"""
    return {
        "Authorization": f"Bearer {context.access_token}",
        "tenant-id": str(context.tenant_id),
        "Content-Type": "application/json",
    }


def scoped_thread_id(context: RequestContext, conversation_id: str, secret: str) -> str:
    """生成账号级内部会话键，不把 Bearer Token 写入 checkpoint。"""
    # principal仅由Java验权响应绑定，不读取网络请求中用户自报的userId。
    # token分支仅兼容旧内存环境；持久化入口会拒绝缺少稳定身份的后端契约。
    subject = (
        f"principal-v2:{context.tenant_id}:{context.principal_user_id}"
        if context.principal_user_id is not None
        else f"{context.tenant_id}:{context.access_token}"
    ).encode()
    namespace = hmac.new(secret.encode(), subject, hashlib.sha256).hexdigest()[:24]
    return f"{namespace}:{conversation_id}"
