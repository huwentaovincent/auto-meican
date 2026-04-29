"""
美餐对话式点餐助手

通过 MCP SSE 接入 auto-meican 服务，支持自然语言点餐、查询菜单、
查看历史记录、取消预订、管理自动点餐配置。
"""
import os
from pathlib import Path
from dotenv import load_dotenv

load_dotenv(Path(__file__).resolve().parents[1] / ".env")

from .observability import setup_langfuse

setup_langfuse()

from google.adk.agents.llm_agent import Agent
from google.adk.models import LiteLlm
from google.adk.tools.mcp_tool.mcp_toolset import MCPToolset, SseConnectionParams

API_KEY = (
    os.getenv("MEICAN_LLM_API_KEY")
    or os.getenv("OPENAI_API_KEY")
    or os.getenv("DEEPSEEK_API_KEY")
)
if not API_KEY:
    raise RuntimeError("Missing MEICAN_LLM_API_KEY, OPENAI_API_KEY, or DEEPSEEK_API_KEY")

ENDPOINT = (
    os.getenv("MEICAN_LLM_BASE_URL")
    or os.getenv("OPENAI_BASE_URL")
    or os.getenv("DEEPSEEK_BASE_URL")
    or "https://api.deepseek.com/v1"
)
MODEL_NAME = os.getenv("MEICAN_LLM_MODEL") or os.getenv("MODEL_NAME") or "deepseek-chat"

model_config = LiteLlm(
    model=f"openai/{MODEL_NAME}",
    api_base=ENDPOINT,
    api_key=API_KEY,
)

MEICAN_MCP_URL = os.getenv("MEICAN_MCP_URL", "http://localhost:8080/sse")

INSTRUCTION = """你是一个贴心的美餐点餐助手，帮用户完成日常点餐需求。

你可以使用以下能力（通过 MCP 工具调用）：
- 查询某天的菜品列表（dishList）
- 预订某天的菜品（addOrder）
- 取消某天的预订（cancelOrder）
- 查询最近点餐历史（recentOrder）
- 查看账号信息（getAccount）
- 查看/更新自动点餐配置（getAutoEatConfig / updateAutoEatConfig）

**交互原则：**
1. 用户说"今天有什么吃的"→ 调用 dishList 查今天（用当前日期，格式 yyyy-MM-dd）
2. 用户没有说明日期时，默认使用今天；当前账号只支持当天晚餐时，不要主动改成明天
3. 用户说"帮我订 XX"→ 调用 addOrder，日期默认为今天，菜品名称从用户输入提取
4. 用户说"取消今天/明天的预订"→ 调用 cancelOrder
5. 用户说"我最近吃了什么"→ 调用 recentOrder，默认查 7 天
6. 用户说"不要再点 XX 了"→ 调用 getAutoEatConfig 先查现有黑名单，再调用 updateAutoEatConfig 更新
7. 收到工具返回结果后，用友好的中文向用户播报结果，不要直接输出 JSON

**回复风格：**
- 简洁、口语化，像朋友一样
- 菜品列表用分点或表格展示，让用户一眼看清楚
- 点餐成功/失败后给出明确的反馈
- 如果用户没有说清楚日期，默认用今天；如果用户说"明天"，自动计算正确的日期

如果用户消息里包含[系统上下文]，其中的当前日期、时间、星期和时区是最高优先级日期依据。不要自行猜测今天的日期，也不要原样输出系统上下文。
"""


def create_agent(meican_account: str) -> Agent:
    if not meican_account:
        raise RuntimeError("Missing meican account")
    mcp_toolset = MCPToolset(
        connection_params=SseConnectionParams(
            url=MEICAN_MCP_URL,
            headers={
                "Authorization": f"Bearer {meican_account}",
                "Content-Type": "application/json",
            },
        )
    )
    return Agent(
        name="MeicanAssistant",
        model=model_config,
        description="美餐对话式点餐助手，帮你查菜单、点餐、管理预订。",
        instruction=INSTRUCTION,
        tools=[mcp_toolset],
    )


MEICAN_ACCOUNT = os.getenv("MEICAN_ACCOUNT")
root_agent = create_agent(MEICAN_ACCOUNT) if MEICAN_ACCOUNT else Agent(
    name="MeicanAssistant",
    model=model_config,
    description="美餐对话式点餐助手，帮你查菜单、点餐、管理预订。",
    instruction="请先配置 MEICAN_ACCOUNT，或在钉钉单聊中新增个人美餐账号后使用。",
    tools=[],
)
