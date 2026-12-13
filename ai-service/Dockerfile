FROM python:3.12-slim
# Apply available Debian security updates
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATH="/app/.venv/bin:$PATH"
WORKDIR /app
# Install pinned uv
COPY --from=ghcr.io/astral-sh/uv:0.9.18 /uv /uvx /bin/
# Install locked production dependencies
COPY pyproject.toml uv.lock ./
RUN uv sync --locked --no-dev --no-install-project
# Application source and migrations
COPY app ./app
COPY alembic ./alembic
COPY alembic.ini ./alembic.ini
# Run as non-root user
RUN useradd --system --uid 10001 app
USER app
EXPOSE 8085
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8085"]