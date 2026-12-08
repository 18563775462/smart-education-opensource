# 安全与数据说明

## 仓库中的数据

本仓库是可公开阅读的源码仓库，**不包含任何真实学校、教师、学生、家长的个人数据，也不包含生产环境地址、账号、口令或密钥**。

- 截图、演示数据、SQL 种子数据均为合成数据（例如「隔离测试学校」「张明 / 李华 / 王芳」）。
- 部署脚本中的 IP、域名、SSH 路径均为占位值（`203.0.113.x`、`edu.example.com`），不能直接用于生产。
- 微信 AppID / AppSecret、OSS AccessKey、模型 API Key 等一律使用 `REPLACE_WITH_YOUR_*` 占位，请通过环境变量或密钥管理服务注入。

## 密钥配置

生产部署时请使用环境变量或密钥文件，不要把真实值写回仓库：

| 配置项 | 环境变量示例 |
| --- | --- |
| 数据库密码 | `SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD` |
| Redis 密码 | `SPRING_DATA_REDIS_PASSWORD` |
| 微信公众号 / 小程序 | `WX_MP_SECRET`、`WX_MINIAPP_SECRET` |
| 对象存储 | `OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET` |
| Agent 模型 | `DEEPSEEK_API_KEY`、`OPENAI_API_KEY` |
| IoT 网关 Token | `IOT_GATEWAY_TOKEN_SECRET` |

如果曾经把真实密钥提交到任何公开仓库，请立即在对应平台轮换密钥；仅删除文件或改写提交不能使旧密钥失效。

## 报告安全问题

请通过 GitHub 仓库的 **Security → Report a vulnerability**（私密安全公告）提交，不要在公开 Issue 中附上利用细节、真实账号或生产地址。

我们会在确认后尽快修复，并在版本说明中致谢（如你希望匿名请注明）。

## 使用范围

本仓库代码基于上游 MIT 协议衍生，**允许查看、学习与在授权范围内使用**。仓库中不包含任何生产数据或商业授权素材；如需将本项目用于商业部署，请自行完成安全评估、数据合规与等保要求。
