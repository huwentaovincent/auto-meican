# 钉钉直连 ADK

钉钉 Stream 模式机器人可以直接调用现有 ADK Agent。

```mermaid
flowchart LR
    User["钉钉用户"] --> DingTalk["钉钉 Stream 机器人"]
    DingTalk --> Adapter["meican_assistant.dingtalk_bot"]
    Adapter --> ADK["Google ADK account-scoped agent"]
    ADK --> MCP["auto-meican MCP SSE"]
    MCP --> Meican["Meican Web/API"]
```

## 前提

- 先启动 Spring Boot 服务：`./scripts/run_server.sh`
- 钉钉用户首次使用时通过机器人单聊新增自己的美餐账号
- 钉钉侧创建企业内部应用，打开机器人能力，消息接收模式选择 `Stream 模式`
- 获取应用的 `ClientID/AppKey` 和 `ClientSecret/AppSecret`

钉钉群机器人 webhook 只适合主动推送提醒，不能处理用户消息。双向对话需要 Stream 模式机器人。

## 配置

`.env`：

```bash
DINGTALK_STREAM_CLIENT_ID=你的钉钉应用 AppKey 或 ClientID
DINGTALK_STREAM_CLIENT_SECRET=你的钉钉应用 AppSecret 或 ClientSecret
MEICAN_MCP_URL=http://localhost:8080/sse
MEICAN_BACKEND_URL=http://localhost:8080
MEICAN_BIND_PUBLIC_BASE_URL=http://localhost:8080
MEICAN_CREDENTIAL_KEY=请填写随机长字符串
MEICAN_LLM_API_KEY=
MEICAN_LLM_BASE_URL=
MEICAN_LLM_MODEL=deepseek-chat
MEICAN_AGENT_TIMEZONE=Asia/Shanghai
LANGFUSE_PUBLIC_KEY=
LANGFUSE_SECRET_KEY=
LANGFUSE_BASE_URL=https://cloud.langfuse.com
```

也可以继续使用现有 `DEEPSEEK_API_KEY` / `DEEPSEEK_BASE_URL`，ADK agent 会自动读取。

配置 `LANGFUSE_PUBLIC_KEY` / `LANGFUSE_SECRET_KEY` 后，钉钉 adapter 会自动启用 Langfuse tracing。每轮 ADK 调用会写入 `dingtalk-adk-turn` trace，并通过 OpenTelemetry 捕获 ADK 的模型调用和工具调用。

`MEICAN_BIND_PUBLIC_BASE_URL` 是用户手机能打开的后端地址；多人或跨网络使用时应配置成 HTTPS 地址。`MEICAN_CREDENTIAL_KEY` 用来加密保存美餐 Cookie，建议使用 `base64:` 加随机 32 字节密钥。

`MEICAN_ACCOUNT` 只用于单用户 ADK web/本地调试；钉钉直连模式会按每个钉钉用户的绑定账号动态创建 MCP 会话。

## 启动

安装/更新 Python 依赖：

```bash
./scripts/setup_agent.sh
```

启动后端：

```bash
./scripts/run_server.sh
```

另开一个终端启动钉钉 adapter：

```bash
./scripts/run_dingtalk_agent.sh
```

## 账号模型

当前钉钉 adapter 是多用户模式：每个钉钉 sender 会绑定到自己的美餐账号。用户首次使用前，需要打开和机器人的单聊，发送：

```text
/bind
```

机器人会返回一个一次性网页链接，用户在网页里输入美餐账号和密码。密码只用于本次登录换取美餐 Cookie，不会进入钉钉聊天记录、ADK prompt 或大模型工具参数；后端只保存加密后的 Cookie。

如果用户在群聊里要求点单但还没有新增账号，机器人只会提醒用户到单聊里发送 `/bind`，不会在群聊里接收密码。

也可以查看当前绑定：

```text
我的账号
```

后端会把钉钉用户和美餐账号映射保存到 `meican_user_binding` 表。

## 日期处理

钉钉 adapter 会在每次调用 ADK 前注入运行时上下文，包括当前日期、时间、星期和时区。这样用户说“今天”“明天”时，模型会按 `MEICAN_AGENT_TIMEZONE` 解析，默认是 `Asia/Shanghai`。
