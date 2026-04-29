"""
Langfuse tracing setup for the Google ADK assistant.

The module is intentionally optional at import time: local development should
continue to work before the agent virtualenv is refreshed with Langfuse deps.
"""
import logging
import os
from contextlib import contextmanager, nullcontext
from typing import Any, Dict, Iterator, Optional

logger = logging.getLogger("auto_meican.langfuse")

_initialized = False
_langfuse_client = None


def is_langfuse_configured() -> bool:
    return bool(os.getenv("LANGFUSE_PUBLIC_KEY") and os.getenv("LANGFUSE_SECRET_KEY"))


def setup_langfuse() -> None:
    global _initialized, _langfuse_client
    if _initialized:
        return

    if not is_langfuse_configured():
        return

    _initialized = True

    try:
        from langfuse import get_client
        from openinference.instrumentation.google_adk import GoogleADKInstrumentor
    except ImportError as exc:
        logger.warning("Langfuse is configured but tracing dependencies are missing: %s", exc)
        return

    try:
        _langfuse_client = get_client()
        GoogleADKInstrumentor().instrument()
        logger.info("Langfuse tracing initialized")
    except Exception:
        logger.exception("Failed to initialize Langfuse tracing")


@contextmanager
def langfuse_observation(
    name: str,
    *,
    user_id: str,
    session_id: str,
    input_data: Any = None,
    metadata: Optional[Dict[str, Any]] = None,
    tags: Optional[list[str]] = None,
) -> Iterator[Any]:
    if _langfuse_client is None:
        with nullcontext(None) as observation:
            yield observation
        return

    try:
        from langfuse import propagate_attributes
    except ImportError:
        with nullcontext(None) as observation:
            yield observation
        return

    with _langfuse_client.start_as_current_observation(as_type="span", name=name) as observation:
        if input_data is not None:
            observation.update(input=input_data)
        with propagate_attributes(
            user_id=user_id,
            session_id=session_id,
            metadata=metadata or {},
            tags=tags or [],
        ):
            yield observation


def flush_langfuse() -> None:
    if _langfuse_client is not None:
        _langfuse_client.flush()
