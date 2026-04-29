"""
ADK entry point - exposes root_agent for `adk web` and `adk run`.
"""
from .agents import root_agent

__all__ = ["root_agent"]
