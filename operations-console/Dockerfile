FROM python:3.12-slim
WORKDIR /app
COPY server.py auth.py /app/
COPY static /app/static
USER 10001:10001
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
EXPOSE 8096
CMD ["python", "server.py"]
