"""
DingTalk Stream adapter for the ADK Meican assistant.

This module receives DingTalk chatbot messages, sends the text to the existing
ADK root_agent, and replies with the final agent answer.
"""
import asyncio
import logging
import os
import re
from datetime import datetime
from pathlib import Path
from typing import Dict
from zoneinfo import ZoneInfo

from dotenv import load_dotenv

load_dotenv(Path(__file__).resolve().parents[1] / ".env")

import dingtalk_stream
from dingtalk_stream import AckMessage
from google.adk.runners import Runner
from google.adk.sessions import InMemorySessionService
from google.genai.types import Content, Part

from .agents import root_agent

APP_NAME = "auto_meican_dingtalk"
DEFAULT_TIMEZONE = "Asia/Shanghai"


def setup_logger() -> logging.Logger:
    logger = logging.getLogger("auto_meican.dingtalk")
    if not logger.handlers:
        handler = logging.StreamHandler()
        handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s %(message)s"))
        logger.addHandler(handler)
    logger.setLevel(os.getenv("DINGTALK_LOG_LEVEL", "INFO").upper())
    return logger


class AdkConversationRunner:
    def __init__(self, logger: logging.Logger):
        self.logger = logger
        self.session_service = InMemorySessionService()
        self.runner = Runner(
            agent=root_agent,
            app_name=APP_NAME,
            session_service=self.session_service,
        )
        self._locks: Dict[str, asyncio.Lock] = {}

    async def ask(self, user_id: str, session_id: str, text: str) -> str:
        lock = self._locks.setdefault(session_id, asyncio.Lock())
        async with lock:
            await self._ensure_session(user_id, session_id)
            message = Content(role="user", parts=[Part(text=self._with_runtime_context(text))])
            final_text = ""
            async for event in self.runner.run_async(
                user_id=user_id,
                session_id=session_id,
                new_message=message,
            ):
                if event.is_final_response() and event.content and event.content.parts:
                    final_text = "".join(part.text or "" for part in event.content.parts).strip()
            return final_text or "我这边没有拿到有效回复。"

    def _with_runtime_context(self, text: str) -> str:
        timezone = os.getenv("MEICAN_AGENT_TIMEZONE", DEFAULT_TIMEZONE)
        now = datetime.now(ZoneInfo(timezone))
        return f"""[系统上下文]
当前日期：{now.date().isoformat()}
当前星期：{self._weekday_name(now.weekday())}
当前时间：{now.strftime("%H:%M:%S")}
当前时区：{timezone}
解析“今天”“明天”“昨天”等相对日期时，必须以上面的当前日期为准。
这段系统上下文只用于理解日期，不要在回复中原样展示。

[用户消息]
{text}"""

    @staticmethod
    def _weekday_name(weekday: int) -> str:
        return ["星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"][weekday]

    async def _ensure_session(self, user_id: str, session_id: str) -> None:
        try:
            session = await self.session_service.get_session(
                app_name=APP_NAME,
                user_id=user_id,
                session_id=session_id,
            )
            if session is not None:
                return
        except Exception:
            self.logger.debug("Session does not exist yet: %s/%s", user_id, session_id)
        await self.session_service.create_session(
            app_name=APP_NAME,
            user_id=user_id,
            session_id=session_id,
        )


class MeicanDingTalkHandler(dingtalk_stream.ChatbotHandler):
    def __init__(self, conversation_runner: AdkConversationRunner, logger: logging.Logger):
        super().__init__()
        self.conversation_runner = conversation_runner
        self.logger = logger

    async def process(self, callback: dingtalk_stream.CallbackMessage):
        incoming_message = dingtalk_stream.ChatbotMessage.from_dict(callback.data)
        text = self._extract_text(incoming_message)
        if not text:
            self.reply_text("我目前只能处理文本消息。", incoming_message)
            return AckMessage.STATUS_OK, "OK"

        user_id = self._safe_id(
            self._first_text(
                getattr(incoming_message, "sender_staff_id", None),
                getattr(incoming_message, "sender_id", None),
                getattr(incoming_message, "sender_nick", None),
                "ding_user",
            )
        )
        session_id = self._safe_id(
            "dt_"
            + self._first_text(getattr(incoming_message, "conversation_id", None), "conversation")
            + "_"
            + user_id
        )
        self.logger.info("DingTalk message from %s in %s: %s", user_id, session_id, text)

        try:
            answer = await self.conversation_runner.ask(user_id=user_id, session_id=session_id, text=text)
        except Exception as exc:
            self.logger.exception("ADK invocation failed")
            answer = f"处理失败：{exc}"
        self.reply_text(answer[:4500], incoming_message)
        return AckMessage.STATUS_OK, "OK"

    @staticmethod
    def _extract_text(incoming_message) -> str:
        text = getattr(incoming_message, "text", None)
        content = getattr(text, "content", "") if text is not None else ""
        return re.sub(r"@\S+", "", content or "").strip()

    @staticmethod
    def _first_text(*values: str) -> str:
        for value in values:
            if value:
                return str(value)
        return ""

    @staticmethod
    def _safe_id(value: str) -> str:
        safe = re.sub(r"[^A-Za-z0-9_.-]+", "_", value)
        return safe[:128] or "default"


def main() -> None:
    logger = setup_logger()
    client_id = os.getenv("DINGTALK_STREAM_CLIENT_ID") or os.getenv("DINGTALK_CLIENT_ID")
    client_secret = os.getenv("DINGTALK_STREAM_CLIENT_SECRET") or os.getenv("DINGTALK_CLIENT_SECRET")
    if not client_id or not client_secret:
        raise RuntimeError("Missing DINGTALK_STREAM_CLIENT_ID/DINGTALK_STREAM_CLIENT_SECRET")

    credential = dingtalk_stream.Credential(client_id, client_secret)
    client = dingtalk_stream.DingTalkStreamClient(credential)
    runner = AdkConversationRunner(logger)
    client.register_callback_handler(
        dingtalk_stream.chatbot.ChatbotMessage.TOPIC,
        MeicanDingTalkHandler(runner, logger),
    )
    logger.info("Starting DingTalk Stream adapter for ADK agent")
    client.start_forever()


if __name__ == "__main__":
    main()
