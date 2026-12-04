from fastapi.testclient import TestClient

from app.main import app


def test_health():
    response = TestClient(app).get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "UP"


from unittest.mock import MagicMock

import psycopg
import pytest
from psycopg_pool import PoolTimeout

from app import main


def test_liveness_without_database(monkeypatch):
    pool = MagicMock(side_effect=RuntimeError("not initialized"))
    monkeypatch.setattr(main, "get_database_pool", pool)
    assert TestClient(app).get("/health/live").status_code == 200
    pool.assert_not_called()


def test_readiness_queries_database(monkeypatch):
    pool = MagicMock()
    connection = pool.connection.return_value.__enter__.return_value
    monkeypatch.setattr(main, "get_database_pool", lambda: pool)
    response = TestClient(app).get("/health/ready")
    assert response.status_code == 200
    assert response.json()["database"] == "UP"
    pool.connection.assert_called_once_with(timeout=2)
    connection.execute.assert_any_call("SELECT 1")


@pytest.mark.parametrize("error", [RuntimeError("not initialized"), PoolTimeout("busy"), psycopg.OperationalError("private connection details")])
def test_readiness_unavailable(monkeypatch, error):
    pool = MagicMock()
    pool.connection.side_effect = error
    monkeypatch.setattr(main, "get_database_pool", lambda: pool)
    response = TestClient(app).get("/health/ready")
    assert response.status_code == 503
    assert response.json()["database"] == "DOWN"
    assert str(error) not in response.text
