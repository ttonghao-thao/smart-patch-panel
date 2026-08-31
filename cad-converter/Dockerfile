FROM python:3.12-alpine

WORKDIR /app
COPY app.py /app/app.py

RUN chmod 0555 /app/app.py
EXPOSE 8090
ENTRYPOINT ["python3", "/app/app.py"]
