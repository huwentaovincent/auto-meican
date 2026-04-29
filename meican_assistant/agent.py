"""
ADK entry point - exposes root_agent for `adk web` and `adk run`.
"""
from .observability import setup_langfuse

setup_langfuse()

from .agents import root_agent

__all__ = ["root_agent"]
