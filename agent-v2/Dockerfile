FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app
COPY pyproject.toml README.md ./
COPY src ./src
RUN pip install --no-cache-dir . \
    && addgroup --system agent \
    && adduser --system --ingroup agent agent \
    && chown -R agent:agent /app

USER agent

EXPOSE 48090
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:48090/api/v2/education-agent/health', timeout=3)"
CMD ["uvicorn", "education_agent_v2.main:app", "--host", "0.0.0.0", "--port", "48090"]
