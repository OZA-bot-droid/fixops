"""AI Service 공용 PostgreSQL Connection Pool. 데이터베이스 연결을 미리 만들어 두고, 필요할 때 재사용하도록 관리"""

import psycopg
from collections.abc import Iterator
from contextlib import contextmanager
from psycopg_pool import ConnectionPool

from app.core.config import get_settings
from app.db.database_url import database_url


_pool: ConnectionPool | None = None


def open_database_pool() -> None:
    """애플리케이션 시작 시 Pool을 초기화한다."""
    global _pool

    if _pool is not None:
        return

    settings = get_settings()

    if settings.db_pool_min_size > settings.db_pool_max_size:
        raise ValueError(
            "DB_POOL_MIN_SIZE cannot exceed DB_POOL_MAX_SIZE"
        )

    url = database_url()

    pool = ConnectionPool(
        conninfo="",
        kwargs={
            "host": url.host,
            "port": url.port,
            "dbname": url.database,
            "user": url.username,
            "password": url.password,
            "connect_timeout": 5,
        },
        min_size=settings.db_pool_min_size,
        max_size=settings.db_pool_max_size,
        timeout=settings.db_pool_timeout_seconds,
        open=False,
    )

    try:
        pool.open(wait=True, timeout=10)
    except Exception:
        pool.close()
        raise

    _pool = pool


def close_database_pool() -> None:
    """애플리케이션 종료 시 Pool을 닫는다."""
    global _pool

    if _pool is not None:
        try:
            _pool.close()
        finally:
            _pool = None


def get_database_pool() -> ConnectionPool:
    """초기화된 Pool을 반환한다."""
    if _pool is None:
        raise RuntimeError(
            "Database pool is not initialized"
        )

    return _pool


@contextmanager
def connect_database() -> Iterator[psycopg.Connection]:
    """Pool에서 연결을 빌리고 작업 후 반환한다."""
    pool = get_database_pool()

    with pool.connection() as connection:
        yield connection
