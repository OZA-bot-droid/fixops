"""Isolate test telemetry and mark external dependencies."""
import os
from pathlib import Path

import pytest

# Disable application telemetry before test modules import app.main.
os.environ["OTEL_ENABLED"] = "false"

TEST_ROOT = Path(__file__).resolve().parent
DB_GROUPS = {("integration", "conversations"), ("integration", "documents"), ("integration", "rag")}

def pytest_collection_modifyitems(items):
    for item in items:
        parts = item.path.relative_to(TEST_ROOT).parts
        if parts[0] == "external":
            item.add_marker(pytest.mark.external)
            item.add_marker(pytest.mark.db)
        elif parts[:2] in DB_GROUPS:
            item.add_marker(pytest.mark.db)
