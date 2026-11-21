"""Prevent local deployment settings or secrets from influencing offline tests."""

import os
import pytest
from pydantic_settings import SettingsConfigDict
from server.config import Settings

@pytest.fixture(autouse=True)
def clean_service_environment(monkeypatch):
    for name in tuple(os.environ):
        if name.startswith(("ROBOT_", "ANTHROPIC_", "OPENROUTER_", "AI_", "GEMINI_")):
            monkeypatch.delenv(name)
    monkeypatch.setattr(
        Settings,
        "model_config",
        SettingsConfigDict(frozen=True, extra="ignore", hide_input_in_errors=True, env_file=None)
    )
