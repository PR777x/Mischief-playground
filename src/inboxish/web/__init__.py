"""Local web dashboard (FastAPI + Jinja2). Runs on your laptop, bound to 127.0.0.1.

FastAPI/uvicorn are optional dependencies (``pip install inboxish[dashboard]``),
so they are only imported when the dashboard is actually used.
"""

from __future__ import annotations

from typing import Any

__all__ = ["create_app", "serve"]


def __getattr__(name: str) -> Any:
    if name in __all__:
        from . import app

        return getattr(app, name)
    raise AttributeError(name)
