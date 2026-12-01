"""PostgreSQL connection dependency shared by conversation and document APIs."""

from collections.abc import Generator

import psycopg

from app.db.connection import connect_database


def get_db_connection() -> Generator[psycopg.Connection, None, None]:
    """Get a pooled DB connection for the duration of a request."""
    with connect_database() as connection:
        yield connection
