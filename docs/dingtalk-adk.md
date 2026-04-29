# 钉钉直连 ADK

如果不想通过 Dify，可以让钉钉 Stream 模式机器人直接调用现有 ADK Agent。

```mermaid
flowchart LR
    User["钉钉用户"] --> DingTalk["钉钉 Stream 机器人"]
    DingTalk --> Adapter["meican_assistant.dingtalk_bot"]
    Adapter --> ADK["Google ADK root_agent"]
    ADK --> MCP["auto-meican MCP SSE"]
    MCP --> Meican["Meican Web/API"]
```

## 前提

- 先启动 Spring Boot 服务：`./scripts/run_server.sh`
- 配好美餐账号：`MEICAN_ACCOUNT`
- 钉钉侧创建企业内部应用，打开机器人能力，消息接收模式选择 `Stream 模式`
- 获取应用的 `ClientID/AppKey` 和 `ClientSecret/AppSecret`

钉钉群机器人 webhook 只适合主动推送提醒，不能处理用户消息。双向对话需要 Stream 模式机器人。

## 配置

`.env`：

```bash
DINGTALK_STREAM_CLIENT_ID=你的钉钉应用 AppKey 或 ClientID
DINGTALK_STREAM_CLIENT_SECRET=你的钉钉应用 AppSecret 或 ClientSecret
MEICAN_MCP_URL=http://localhost:8080/sse
MEICAN_ACCOUNT=你的美餐账号
MEICAN_LLM_API_KEY=
MEICAN_LLM_BASE_URL=
MEICAN_LLM_MODEL=deepseek-chat
MEICAN_AGENT_TIMEZONE=Asia/Shanghai
```

也可以继续使用现有 `DEEPSEEK_API_KEY` / `DEEPSEEK_BASE_URL`，ADK agent 会自动读取。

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

当前 ADK agent 是单账号模式：所有钉钉消息都会用 `.env` 中的 `MEICAN_ACCOUNT` 访问 MCP。个人使用或单群固定账号足够。

如果后续要多用户，每个钉钉 sender 绑定不同美餐账号，需要把 MCP toolset 改成按消息动态注入 `Authorization: Bearer <account>`，或者在 Spring 后端增加钉钉用户到美餐账号的映射表。

## 日期处理

钉钉 adapter 会在每次调用 ADK 前注入运行时上下文，包括当前日期、时间、星期和时区。这样用户说“今天”“明天”时，模型会按 `MEICAN_AGENT_TIMEZONE` 解析，默认是 `Asia/Shanghai`。
