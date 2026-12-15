FROM python:3.12-slim
RUN groupadd -g 10001 monitor && useradd -u 10001 -g monitor -M monitor && mkdir /data && chown monitor:monitor /data
RUN apt-get update && apt-get install -y --no-install-recommends postgresql-client && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY monitor.py observability.py /app/
COPY health_checks.py history.py /app/
USER 10001:10001
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
EXPOSE 8095
CMD ["python", "/app/monitor.py"]
