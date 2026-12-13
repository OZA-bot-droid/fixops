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
# Application source
COPY app ./app
# Generated protobuf and gRPC modules
COPY fixops ./fixops
# Verify gRPC imports during image build
RUN python -c "from fixops.schedule.v1 import schedule_pb2, schedule_pb2_grpc; from app.clients.schedule_grpc_client import ScheduleGrpcClient"
# Run as non-root user
RUN useradd --system --uid 10001 app
USER app
EXPOSE 8090
CMD ["python", "-m", "app.server"]