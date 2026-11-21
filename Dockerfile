FROM python:3.11-slim

WORKDIR /app

COPY server/requirements.txt requirements.txt
RUN pip install --no-cache-dir -r requirements.txt

COPY server/ server/

ENV ROBOT_HOST=0.0.0.0
ENV ROBOT_PORT=8000
ENV AI_PROVIDER=gemini
ENV GEMINI_MODEL=gemini-3.5-flash-lite

EXPOSE 8000

CMD ["python", "-m", "server"]
