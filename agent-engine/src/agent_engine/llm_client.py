"""Groq OpenAI-compatible JSON completion client behind a testable Protocol."""

from __future__ import annotations

import os
from typing import Protocol

import httpx
from pydantic import BaseModel, Field

DEFAULT_GROQ_BASE_URL = "https://api.groq.com/openai/v1"
DEFAULT_GROQ_MODEL = "llama-3.3-70b-versatile"


class LLMClientError(RuntimeError):
    """Raised on network, auth, rate-limit, or malformed API responses from Groq."""


class LLMResponse(BaseModel):
    content: str
    prompt_tokens: int = Field(default=0, ge=0)
    completion_tokens: int = Field(default=0, ge=0)
    total_tokens: int = Field(default=0, ge=0)
    model: str = ""


class LLMClient(Protocol):
    def complete_json(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
    ) -> LLMResponse: ...


class GroqClient:
    """Thin httpx client for Groq's OpenAI-compatible chat completions endpoint."""

    def __init__(
        self,
        api_key: str | None = None,
        model: str | None = None,
        base_url: str | None = None,
        timeout_seconds: float = 20.0,
        http_client: httpx.Client | None = None,
    ) -> None:
        resolved_key = api_key if api_key is not None else os.getenv("GROQ_API_KEY", "")
        if not resolved_key.strip():
            raise LLMClientError("GROQ_API_KEY is not set.")
        self._api_key = resolved_key.strip()
        self._model = (model or os.getenv("GROQ_MODEL") or DEFAULT_GROQ_MODEL).strip()
        self._base_url = (base_url or os.getenv("GROQ_BASE_URL") or DEFAULT_GROQ_BASE_URL).rstrip(
            "/"
        )
        self._timeout = timeout_seconds
        self._external_client = http_client

    def complete_json(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
    ) -> LLMResponse:
        endpoint = f"{self._base_url}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self._api_key}",
            "Content-Type": "application/json",
        }
        payload: dict[str, object] = {
            "model": self._model,
            "messages": messages,
            "temperature": temperature,
            "response_format": {"type": "json_object"},
        }

        try:
            if self._external_client is not None:
                response = self._external_client.post(
                    endpoint,
                    headers=headers,
                    json=payload,
                    timeout=self._timeout,
                )
            else:
                with httpx.Client(timeout=self._timeout) as client:
                    response = client.post(endpoint, headers=headers, json=payload)
        except httpx.TimeoutException as exc:
            raise LLMClientError(f"Groq request timed out: {exc}") from exc
        except httpx.HTTPError as exc:
            raise LLMClientError(f"Groq HTTP error: {exc}") from exc

        if response.status_code != 200:
            raise LLMClientError(
                f"Groq API returned HTTP {response.status_code}: {response.text[:300]}"
            )

        try:
            data = response.json()
            choice = data["choices"][0]
            content = str(choice["message"]["content"])
            usage = data.get("usage") or {}
            prompt_tokens = int(usage.get("prompt_tokens") or 0)
            completion_tokens = int(usage.get("completion_tokens") or 0)
            total_tokens = int(usage.get("total_tokens") or (prompt_tokens + completion_tokens))
            model_name = str(data.get("model") or self._model)
        except (KeyError, IndexError, TypeError, ValueError) as exc:
            raise LLMClientError(f"Malformed Groq API response payload: {exc}") from exc

        return LLMResponse(
            content=content,
            prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens,
            total_tokens=total_tokens,
            model=model_name,
        )
