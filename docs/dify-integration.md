# Dify 接入说明

本项目推荐让 Dify 接管对话和工具编排，`auto-meican` 继续负责美餐账号、Cookie/Token、SQLite 状态、菜品查询、下单和 Quartz 定时任务。

## 接入方式

推荐使用 `docs/dify-openapi.yaml` 在 Dify 中创建 Custom Tool。

```mermaid
flowchart LR
    User["用户"] --> Dify["Dify Chatflow / Agent"]
    Dify --> Tool["Custom Tool\nOpenAPI"]
    Tool --> Server["auto-meican\nSpring Boot"]
    Server --> DB[("SQLite")]
    Server --> Meican["Meican Web/API"]
```

## 本地准备

启动后端：

```bash
./scripts/run_server.sh
```

首次使用前仍然需要配置美餐账号：

```bash
curl -X POST http://localhost:8080/api/meicanAccount/addAccount \
  -H 'Content-Type: application/json' \
  -d '{
    "accountName": "你的美餐账号",
    "accountCookie": "remember=xxxx",
    "accountPassword": ""
  }'
```

## 导入 Dify

1. 在 Dify 进入 `Tools`。
2. 创建 `Custom Tool`，选择 OpenAPI/Swagger 导入。
3. 粘贴或上传 `docs/dify-openapi.yaml`。
4. 配置工具凭据：
   - Header 名称：`X-Meican-Account`
   - Header 值：你的美餐账号名
5. 如果 Dify 和后端不在同一个网络，修改 OpenAPI 的 `servers.url`：
   - Dify Docker、后端跑在 macOS 宿主机：`http://host.docker.internal:8080`
   - Dify 和后端同一个 docker compose 网络：`http://auto-meican:8080`
   - Dify Cloud 或外部部署：使用可访问的 HTTPS 地址

## Dify 应用建议

应用类型优先选 `Chatflow` 或 `Agent`。系统提示词可以从当前 ADK agent 迁移，建议使用下面这版：

```text
你是一个美餐点餐助手，帮用户完成日常点餐需求。

你可以使用工具完成：
- 查询某天的菜品列表
- 预订某天的菜品
- 取消某天的预订
- 查询最近点餐历史
- 查看账号配置状态
- 查看或更新自动点餐配置
- 更新美餐账号密码
- 根据偏好推荐菜品

交互规则：
1. 用户问“今天有什么吃的”时，调用 listDishes，date 用今天，格式 yyyy-MM-dd。
2. 用户没说明日期时，默认今天；用户说“明天”时，换算成 yyyy-MM-dd。
3. 用户说“帮我订 XX”时，调用 addOrder，dishName 填用户要订的菜名或关键词。
4. 用户说“取消今天/明天的预订”时，调用 cancelOrder。
5. 用户说“我最近吃了什么”时，调用 recentOrders，days 默认 7。
6. 用户说“不要再点 XX 了”时，先调用 getAutoEatConfig，再调用 updateAutoEatConfig 合并黑名单。
7. 只有用户明确要求更新密码时，才调用 updateAccountPassword。
8. 工具返回 code 不是 200 时，向用户解释失败原因，不要假装成功。

回复要求：
- 用简洁中文回复。
- 菜品列表优先按餐厅分组，展示菜名和价格。
- 下单、取消、配置更新后给出明确结果。
- 不要向用户展示原始 JSON。
```

## 已暴露工具

| operationId | 方法 | 路径 | 用途 |
| --- | --- | --- | --- |
| `listDishes` | GET | `/api/dify/dishes` | 查询菜品 |
| `addOrder` | POST | `/api/dify/orders` | 预订菜品 |
| `cancelOrder` | POST | `/api/dify/orders/cancel` | 取消预订 |
| `recentOrders` | GET | `/api/dify/orders/recent` | 查询近期记录 |
| `getAccount` | GET | `/api/dify/account` | 查看账号配置状态 |
| `updateAccountPassword` | PUT | `/api/dify/account/password` | 更新账号密码 |
| `getAutoEatConfig` | GET | `/api/dify/auto-eat-config` | 查看自动点餐配置 |
| `updateAutoEatConfig` | PUT | `/api/dify/auto-eat-config` | 更新自动点餐配置 |
| `recommendDish` | GET | `/api/dify/recommendation` | 后端推荐菜品 |

`updateAutoEatConfig` 中未传的 `noOrderDishes`、`likes`、`restrictions` 会保留原值。让 Dify 修改黑名单时，建议先调用 `getAutoEatConfig`，再合并后调用更新接口。

## 快速验证

```bash
curl 'http://localhost:8080/api/dify/dishes' \
  -H 'X-Meican-Account: 你的美餐账号'
```

预订今天的菜：

```bash
curl -X POST 'http://localhost:8080/api/dify/orders' \
  -H 'Content-Type: application/json' \
  -H 'X-Meican-Account: 你的美餐账号' \
  -d '{"dishName":"宫保鸡丁"}'
```

## 注意事项

- Dify 工具只传账号名，账号密码和 Cookie 仍保存在 `auto-meican` 的 SQLite 中。
- `getAccount` 不返回密码或 Cookie 明文，只返回是否已配置。
- 定时点餐仍由 Spring Quartz 执行；不需要在 Dify 里重复建定时任务。
- 如果需要把定时调度迁到 Dify，建议后续再增加专门的 job endpoint，而不是让 Dify 直接操作数据库。

## 钉钉定时提醒

后端支持用 Spring cron 定时调用钉钉群机器人，适合每天提醒用户去 Dify 里订餐。默认关闭，配置 `.env` 后重启服务即可：

```bash
MEICAN_REMINDER_ENABLED=true
MEICAN_REMINDER_CRON="0 30 10 * * *"
MEICAN_REMINDER_ZONE=Asia/Shanghai
MEICAN_REMINDER_TITLE=美餐订餐提醒
MEICAN_REMINDER_TEXT="今天是 {date}，记得订餐。可以在 Dify 里问：今天有什么吃的 / 帮我订 XX"
DINGTALK_BOT_WEBHOOK="https://oapi.dingtalk.com/robot/send?access_token=xxxx"
DINGTALK_BOT_SECRET="SECxxxx"
```

`MEICAN_REMINDER_CRON` 使用 Spring cron 六段格式：`秒 分 时 日 月 周`。例如：

| 需求 | cron |
| --- | --- |
| 每天 10:30 | `0 30 10 * * *` |
| 工作日 10:30 | `0 30 10 * * MON-FRI` |
| 每天 9:50 和 10:50 | `0 50 9,10 * * *` |

如果希望提醒里带当天菜品摘要，可以配置：

```bash
MEICAN_REMINDER_ACCOUNT=你的美餐账号
MEICAN_REMINDER_INCLUDE_DISHES=true
MEICAN_REMINDER_MAX_DISHES=8
```

钉钉 @ 人：

```bash
DINGTALK_BOT_AT_ALL=false
DINGTALK_BOT_AT_MOBILES="13800000000,13900000000"
```
