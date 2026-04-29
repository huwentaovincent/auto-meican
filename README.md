# auto-meican

美餐点餐agent：Spring Boot MCP 服务 + Google ADK Agent。

## 架构

```mermaid
flowchart LR
    User["用户"] --> Agent["meican_assistant\nGoogle ADK Agent"]
    Agent -->|"MCP SSE"| Server["auto-meican\nSpring Boot MCP Server"]
    Server --> Tools["MCP Tools\nDishService / AccountService"]
    Tools --> DB[("SQLite\n./data/meican.db")]
    Tools --> Meican["Meican Web/API"]
```

## 目录约定

- `src/main/java`：Spring Boot 后端、MCP 工具、点餐业务逻辑。
- `src/main/resources/db/schema.sql`：SQLite 表结构初始化脚本。
- `meican_assistant`：ADK agent 入口，导出 `root_agent`。
- `scripts`：本地启动脚本。
- `data`：本地运行数据库目录


## 配置

所有本地配置统一放在根目录 `.env`：

```bash
cp .env.example .env
```

至少填写：

```properties
MEICAN_ACCOUNT=你的美餐账号
DEEPSEEK_API_KEY=你的模型 API Key
```

常用配置：

```properties
SERVER_PORT=8080
MEICAN_DB_PATH=./data/meican.db
MEICAN_MCP_URL=http://localhost:8080/sse
ADK_PORT=8081
MEICAN_DEFAULT_DATE_OFFSET_DAYS=0
MEICAN_CALENDAR_TITLE=
LANGFUSE_PUBLIC_KEY=
LANGFUSE_SECRET_KEY=
LANGFUSE_BASE_URL=https://cloud.langfuse.com
```

## 本地启动

初始化 agent 虚拟环境：

```bash
./scripts/setup_agent.sh
```

如果配置了 `LANGFUSE_PUBLIC_KEY` / `LANGFUSE_SECRET_KEY`，ADK agent 会在启动时自动启用 Langfuse tracing。钉钉直连模式会把每轮请求记录为 `dingtalk-adk-turn`，并附带 DingTalk user、ADK session、渠道和美餐账号哈希，避免把原始美餐账号写入 trace metadata。

分别启动 Spring Boot MCP 服务和 ADK Agent：

```bash
./scripts/run_server.sh
./scripts/run_meican_agent.sh
```

首次配置美餐账号建议使用钉钉单聊 `/bind` 生成的一次性网页链接。密码只在绑定页提交一次，后端换取美餐 Cookie 后不会保存密码；Cookie 会使用 `MEICAN_CREDENTIAL_KEY` 加密后落到 SQLite。

如果需要用命令行手动配置，可以提交 Cookie，后端会加密保存：

```bash
curl -X POST http://localhost:8080/api/meicanAccount/addAccount \
  -H 'Content-Type: application/json' \
  -d '{
    "accountName": "你的美餐账号",
    "accountCookie": "remember=xxxx"
  }'
```

也可以一条命令同时启动后端和 agent：

```bash
./scripts/run_all.sh
```

默认入口：

- MCP SSE: `http://localhost:8080/sse`
- ADK Web: `http://localhost:8081`
- Swagger UI: `http://localhost:8080/swagger-ui.html`

## 钉钉直连 ADK

可以用钉钉 Stream 模式直接接入 ADK Agent：

```bash
./scripts/setup_agent.sh
./scripts/run_server.sh
./scripts/run_dingtalk_agent.sh
```

需要在 `.env` 配置：

```properties
DINGTALK_STREAM_CLIENT_ID=钉钉应用 AppKey/ClientID
DINGTALK_STREAM_CLIENT_SECRET=钉钉应用 AppSecret/ClientSecret
MEICAN_MCP_URL=http://localhost:8080/sse
MEICAN_BACKEND_URL=http://localhost:8080
MEICAN_BIND_PUBLIC_BASE_URL=http://localhost:8080
MEICAN_CREDENTIAL_KEY=base64:请填随机32字节密钥
```

钉钉侧需要创建企业内部应用，打开机器人能力，并把消息接收模式设为 Stream 模式。群机器人 webhook 只能主动发消息，不能承载这种双向对话。

用户首次使用前，需要在机器人单聊里发送 `/bind`，再打开一次性网页链接完成绑定。不要在聊天消息里发送美餐密码。后端也支持用 cron 定时发送钉钉群提醒，例如每天 11:00 提醒订餐。定时提醒使用企业内部应用机器人群发接口，不依赖群机器人 webhook；需要配置 `DINGTALK_ROBOT_OPEN_CONVERSATION_ID` 和 `DINGTALK_ROBOT_CODE`。

## Docker

Docker 只打包 Spring Boot 后端；ADK agent 用本地 bash/venv 跑，避免每次构建下载大量 Python 依赖。

```bash
docker compose up --build
```

Docker 下 SQLite 数据会落在宿主机 `./data/meican.db`。

## 测试

```bash
./mvnw test
```

## Agent 流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as ADK Agent
    participant M as MCP Toolset
    participant S as Spring MCP Server
    participant B as 美餐业务服务
    participant X as SQLite / Meican API

    U->>A: 今天有什么吃的？
    A->>M: 调用 dishList(date=today)
    M->>S: SSE MCP 请求
    S->>B: DishService.dishList
    B->>X: 认证并查询菜单
    X-->>B: 菜品列表
    B-->>S: JsonResult
    S-->>M: MCP tool result
    M-->>A: 工具结果
    A-->>U: 中文整理后的菜单
```
