# Build context is the chess-uci-server root (deploy/linux/chess.py etc. are
# symlinks that point outside deploy/linux, which Docker refuses to follow).
#   docker compose -f deploy/linux/docker-compose.yml build
#   docker build -f deploy/linux/Dockerfile -t chess-uci-server .
FROM python:3.12-slim

# Debian's packaged Stockfish (installed as /usr/games/stockfish). This is an
# older release from the Debian archive, NOT Stockfish 19. For a current or
# different engine, mount binaries into /app/engines (see README.md).
RUN apt-get update && \
    apt-get install -y --no-install-recommends stockfish && \
    rm -rf /var/lib/apt/lists/*

# Unprivileged runtime user
RUN useradd --system --uid 10001 --home-dir /app --shell /usr/sbin/nologin chess

WORKDIR /app

# Install Python dependencies
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Copy application files
COPY chess.py server_setup.py relay_server.py deploy/linux/docker-entrypoint.sh ./

# docker-entrypoint.sh creates the configuration, token and certificate in
# the data volume on first start. Engines in /app/engines are auto-discovered.
RUN mkdir -p /app/engines /app/data && chown -R chess:chess /app

USER chess

# Engine ports (override in docker-compose or via -p)
EXPOSE 9998
# Relay server port
EXPOSE 19000

# Configuration, certificate, logs and connection file
VOLUME ["/app/data"]
WORKDIR /app/data

ENTRYPOINT ["sh", "/app/docker-entrypoint.sh"]
