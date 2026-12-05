FROM python:3.12-slim

RUN useradd --create-home --shell /usr/sbin/nologin --uid 10001 appuser

WORKDIR /app
COPY pyproject.toml ./
COPY app ./app

RUN pip install --no-cache-dir . && mkdir -p /data && chown -R appuser:appuser /app /data

USER appuser

ENV BRIDGE_HOST=0.0.0.0 \
    BRIDGE_PORT=8780 \
    BRIDGE_DB_PATH=/data/bridge.db \
    TZ=Asia/Shanghai

EXPOSE 8780

CMD ["uvicorn", "app.main:get_app", "--factory", "--host", "0.0.0.0", "--port", "8780", "--no-server-header"]
