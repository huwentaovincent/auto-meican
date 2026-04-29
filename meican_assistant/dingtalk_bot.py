"""
DingTalk Stream adapter for the ADK Meican assistant.

This module receives DingTalk chatbot messages, sends the text to the existing
ADK root_agent, and replies with the final agent answer.
"""
import asyncio
import hashlib
import logging
import os
import re
from datetime import datetime
from pathlib import Path
from time import monotonic
from typing import Dict, Optional
from urllib.parse import quote, urlparse
from zoneinfo import ZoneInfo

from dotenv import load_dotenv

load_dotenv(Path(__file__).resolve().parents[1] / ".env")

from .observability import flush_langfuse, langfuse_observation, setup_langfuse

setup_langfuse()

import dingtalk_stream
import requests
from dingtalk_stream import AckMessage
from google.adk.runners import Runner
from google.adk.sessions import InMemorySessionService
from google.genai.types import Content, Part

from .agents import create_agent

APP_NAME = "auto_meican_dingtalk"
DEFAULT_TIMEZONE = "Asia/Shanghai"
MESSAGE_DEDUPE_TTL_SECONDS = 5 * 60
SUCCESS_CODE = 200
DEFAULT_GROUP_CONVERSATION_ID_FILE = "data/dingtalk_group_conversation_id"


def _env_int(name: str, default: int, minimum: int = 1) -> int:
    try:
        return max(minimum, int(os.getenv(name, str(default))))
    except ValueError:
        return default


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
        self.runners: Dict[str, Runner] = {}
        self._locks: Dict[str, asyncio.Lock] = {}
        self._session_last_used: Dict[str, float] = {}
        self.max_session_events = _env_int("MEICAN_ADK_MAX_SESSION_EVENTS", 40, minimum=4)
        self.session_idle_ttl_seconds = _env_int("MEICAN_ADK_SESSION_IDLE_SECONDS", 2 * 60 * 60, minimum=60)

    async def ask(self, user_id: str, session_id: str, text: str, meican_account: str) -> str:
        lock = self._locks.setdefault(session_id, asyncio.Lock())
        async with lock:
            session_key = self._session_key(user_id, session_id)
            await self._cleanup_idle_sessions(exclude_key=session_key)
            await self._ensure_session(user_id, session_id)
            message = Content(role="user", parts=[Part(text=self._with_runtime_context(text))])
            final_text = ""
            runner = self._runner_for_account(meican_account)
            try:
                with langfuse_observation(
                    "dingtalk-adk-turn",
                    user_id=user_id,
                    session_id=session_id,
                    input_data={"message": text},
                    metadata={
                        "app_name": APP_NAME,
                        "channel": "dingtalk",
                        "meican_account_hash": self._stable_hash(meican_account),
                    },
                    tags=["auto-meican", "google-adk", "dingtalk"],
                ) as observation:
                    async for event in runner.run_async(
                        user_id=user_id,
                        session_id=session_id,
                        new_message=message,
                    ):
                        if event.is_final_response() and event.content and event.content.parts:
                            final_text = "".join(part.text or "" for part in event.content.parts).strip()
                    answer = final_text or "我这边没有拿到有效回复。"
                    if observation is not None:
                        observation.update(output=answer)
                    return answer
            finally:
                flush_langfuse()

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

    def _runner_for_account(self, meican_account: str) -> Runner:
        runner = self.runners.get(meican_account)
        if runner is not None:
            return runner
        runner = Runner(
            agent=create_agent(meican_account),
            app_name=APP_NAME,
            session_service=self.session_service,
        )
        self.runners[meican_account] = runner
        return runner

    async def _ensure_session(self, user_id: str, session_id: str) -> None:
        session_key = self._session_key(user_id, session_id)
        try:
            session = await self.session_service.get_session(
                app_name=APP_NAME,
                user_id=user_id,
                session_id=session_id,
            )
            if session is not None and len(getattr(session, "events", [])) < self.max_session_events:
                self._session_last_used[session_key] = monotonic()
                return
            if session is not None:
                await self.session_service.delete_session(
                    app_name=APP_NAME,
                    user_id=user_id,
                    session_id=session_id,
                )
                self.logger.info("Reset ADK session after %s events: %s", len(session.events), session_id)
        except Exception:
            self.logger.debug("Session does not exist yet: %s/%s", user_id, session_id)
        await self.session_service.create_session(
            app_name=APP_NAME,
            user_id=user_id,
            session_id=session_id,
        )
        self._session_last_used[session_key] = monotonic()

    async def _cleanup_idle_sessions(self, exclude_key: Optional[str] = None) -> None:
        now = monotonic()
        expired_keys = [
            key
            for key, last_used in self._session_last_used.items()
            if key != exclude_key and now - last_used > self.session_idle_ttl_seconds
        ]
        for key in expired_keys:
            user_id, session_id = key.split(":", 1)
            session_lock = self._locks.get(session_id)
            if session_lock is not None and session_lock.locked():
                continue
            await self.session_service.delete_session(
                app_name=APP_NAME,
                user_id=user_id,
                session_id=session_id,
            )
            self._session_last_used.pop(key, None)
            self._locks.pop(session_id, None)

    @staticmethod
    def _session_key(user_id: str, session_id: str) -> str:
        return f"{user_id}:{session_id}"

    @staticmethod
    def _stable_hash(value: str) -> str:
        return hashlib.sha256(value.encode("utf-8")).hexdigest()[:16]


class MeicanBindingClient:
    def __init__(self):
        self.base_url = self._resolve_base_url().rstrip("/")
        self.session = requests.Session()
        self.timeout_seconds = float(os.getenv("MEICAN_BACKEND_TIMEOUT_SECONDS", "15"))

    def get_binding(self, external_user_id: str) -> Optional[str]:
        url = f"{self.base_url}/api/dingtalk/users/{quote(external_user_id, safe='')}/account"
        payload = self._get_json(url)
        data = payload.get("data") or {}
        if data.get("bound"):
            return data.get("accountName")
        return None

    def create_binding_link(self, external_user_id: str) -> tuple[str, str]:
        url = f"{self.base_url}/api/dingtalk/users/{quote(external_user_id, safe='')}/binding-links"
        payload = self._post_json(url, {})
        data = payload.get("data") or {}
        binding_url = data.get("bindingUrl")
        expires_at = data.get("expiresAt", "")
        if not binding_url:
            raise RuntimeError("后端没有返回绑定链接")
        return binding_url, expires_at

    def _get_json(self, url: str) -> dict:
        response = self.session.get(url, timeout=self.timeout_seconds)
        return self._parse_response(response)

    def _post_json(self, url: str, body: dict) -> dict:
        response = self.session.post(url, json=body, timeout=self.timeout_seconds)
        return self._parse_response(response)

    @staticmethod
    def _parse_response(response: requests.Response) -> dict:
        try:
            payload = response.json()
        except ValueError as exc:
            raise RuntimeError(f"后端返回非 JSON 响应：HTTP {response.status_code}") from exc
        if response.status_code >= 400:
            raise RuntimeError(payload.get("msg") or f"HTTP {response.status_code}")
        if payload.get("code") != SUCCESS_CODE:
            raise RuntimeError(payload.get("msg") or "后端返回失败")
        return payload

    @staticmethod
    def _resolve_base_url() -> str:
        explicit = os.getenv("MEICAN_BACKEND_URL") or os.getenv("MEICAN_SERVER_URL")
        if explicit:
            return explicit
        mcp_url = os.getenv("MEICAN_MCP_URL", "http://localhost:8080/sse")
        parsed = urlparse(mcp_url)
        if not parsed.scheme or not parsed.netloc:
            raise RuntimeError("无法从 MEICAN_MCP_URL 推断后端地址，请配置 MEICAN_BACKEND_URL")
        return f"{parsed.scheme}://{parsed.netloc}"


class MeicanDingTalkHandler(dingtalk_stream.ChatbotHandler):
    def __init__(
        self,
        conversation_runner: AdkConversationRunner,
        binding_client: MeicanBindingClient,
        logger: logging.Logger,
    ):
        super().__init__()
        self.conversation_runner = conversation_runner
        self.binding_client = binding_client
        self.logger = logger
        self._seen_message_ids: Dict[str, float] = {}

    async def process(self, callback: dingtalk_stream.CallbackMessage):
        incoming_message = dingtalk_stream.ChatbotMessage.from_dict(callback.data)
        if self._is_duplicate_message(incoming_message):
            self.logger.info("Duplicate DingTalk message ignored: %s", getattr(incoming_message, "message_id", ""))
            return AckMessage.STATUS_OK, "OK"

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
        conversation_id = self._first_text(getattr(incoming_message, "conversation_id", None), "conversation")
        direct_chat = self._is_direct_chat(incoming_message)
        if not direct_chat:
            self._remember_group_conversation(conversation_id)
        self.logger.info("DingTalk message from %s in %s: %s", user_id, conversation_id, self._masked_text(text))

        if self._looks_like_bind_intent(text):
            if not direct_chat:
                self.reply_text(self._binding_help(None, direct_chat=False), incoming_message)
                return AckMessage.STATUS_OK, "OK"
            try:
                binding_url, expires_at = self.binding_client.create_binding_link(user_id)
                message = "请打开这个一次性链接完成美餐账号绑定：\n" + binding_url
                if expires_at:
                    message += f"\n\n链接有效期至：{expires_at}"
                message += "\n\n请先连接 walle-office Wi-Fi 后再打开链接。不要在聊天里发送美餐密码。"
                self.reply_text(message, incoming_message)
            except Exception as exc:
                self.logger.exception("Create Meican binding link failed")
                self.reply_text(f"创建绑定链接失败：{exc}", incoming_message)
            return AckMessage.STATUS_OK, "OK"

        if self._is_binding_status_command(text):
            try:
                account = self.binding_client.get_binding(user_id)
            except Exception as exc:
                self.logger.exception("Get Meican binding failed")
                self.reply_text(f"查询绑定失败：{exc}", incoming_message)
                return AckMessage.STATUS_OK, "OK"
            if account:
                self.reply_text(f"你当前绑定的美餐账号是：{account}", incoming_message)
            else:
                self.reply_text(self._binding_help(None, direct_chat), incoming_message)
            return AckMessage.STATUS_OK, "OK"

        try:
            meican_account = self.binding_client.get_binding(user_id)
        except Exception as exc:
            self.logger.exception("Get Meican binding failed")
            self.reply_text(f"查询绑定失败：{exc}", incoming_message)
            return AckMessage.STATUS_OK, "OK"
        if not meican_account:
            self.reply_text(self._binding_help(None, direct_chat), incoming_message)
            return AckMessage.STATUS_OK, "OK"

        session_id = self._safe_id("dt_" + conversation_id + "_" + user_id + "_" + meican_account)

        try:
            answer = await self.conversation_runner.ask(
                user_id=user_id,
                session_id=session_id,
                text=text,
                meican_account=meican_account,
            )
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
    def _is_binding_status_command(text: str) -> bool:
        return text.strip() in {"我的账号", "绑定状态", "查看绑定", "当前账号"}

    @staticmethod
    def _looks_like_bind_intent(text: str) -> bool:
        compact = text.strip()
        return compact == "/bind" or re.match(r"^(绑定|添加|新增|登录|登陆)", compact) is not None

    @staticmethod
    def _binding_help(account_name: Optional[str], direct_chat: bool) -> str:
        if direct_chat:
            return (
                "你还没有新增美餐账号。\n"
                "请在当前单聊发送 /bind，我会给你一个一次性网页链接完成绑定。\n\n"
                "不要在聊天里发送美餐密码。"
            )
        return (
            "你还没有新增美餐账号。为了避免密码发到群里，请打开和机器人的单聊发送 /bind。\n\n"
            "绑定成功后再回到群里点单。"
        )

    @staticmethod
    def _masked_text(text: str) -> str:
        masked = re.sub(r"((?:密码|password|pwd)\s*[:：= ]+)\S+", r"\1******", text, flags=re.IGNORECASE)
        return re.sub(
            r"^((?:绑定|添加|新增|登录|登陆)(?:美餐|账号|账户)?\s+\S+\s+)\S+$",
            r"\1******",
            masked,
        )

    @staticmethod
    def _is_direct_chat(incoming_message) -> bool:
        return str(getattr(incoming_message, "conversation_type", "")) == "1"

    def _remember_group_conversation(self, conversation_id: str) -> None:
        if not conversation_id or conversation_id == "conversation":
            return
        path = Path(os.getenv("DINGTALK_GROUP_CONVERSATION_ID_FILE", DEFAULT_GROUP_CONVERSATION_ID_FILE))
        if not path.is_absolute():
            path = Path(__file__).resolve().parents[1] / path
        try:
            path.parent.mkdir(parents=True, exist_ok=True)
            if path.exists() and path.read_text().strip() == conversation_id:
                return
            path.write_text(conversation_id + "\n")
            self.logger.info("Recorded DingTalk group conversation id to %s", path)
        except Exception:
            self.logger.exception("Failed to record DingTalk group conversation id")

    def _is_duplicate_message(self, incoming_message) -> bool:
        message_id = getattr(incoming_message, "message_id", None)
        if not message_id:
            return False
        now = monotonic()
        if len(self._seen_message_ids) > 1000:
            self._seen_message_ids = {
                key: seen_at
                for key, seen_at in self._seen_message_ids.items()
                if now - seen_at <= MESSAGE_DEDUPE_TTL_SECONDS
            }
        key = "%s:%s" % (getattr(incoming_message, "conversation_id", ""), message_id)
        if key in self._seen_message_ids:
            return True
        self._seen_message_ids[key] = now
        return False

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
    binding_client = MeicanBindingClient()
    client.register_callback_handler(
        dingtalk_stream.chatbot.ChatbotMessage.TOPIC,
        MeicanDingTalkHandler(runner, binding_client, logger),
    )
    logger.info("Starting DingTalk Stream adapter for ADK agent")
    client.start_forever()


if __name__ == "__main__":
    main()
