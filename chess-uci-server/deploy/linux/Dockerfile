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
COPY chess.py server_setup.py relay_server.py ./

# Default config: example_config.json with the apt engine registered
# explicitly, logs and the connection file under /app/data. Extra engines
# placed in /app/engines are still auto-discovered (engine_directory).
COPY example_config.json ./
RUN python -c "import json; c = json.load(open('example_config.json')); \
c['engines'] = {'Stockfish': {'path': '/usr/games/stockfish', 'port': 9998}}; \
c['default_engine'] = 'Stockfish'; \
c['base_log_dir'] = '/app/data'; \
c['connection_file_path'] = '/app/data/connection.chessuci'; \
json.dump(c, open('config.json', 'w'), indent=2)" && \
    mkdir -p /app/engines /app/data && \
    chown -R chess:chess /app

USER chess

# Engine ports (override in docker-compose or via -p)
EXPOSE 9998
# Relay server port
EXPOSE 19000

# Data volume for logs and the generated connection file
VOLUME ["/app/data"]

ENTRYPOINT ["python", "chess.py"]
