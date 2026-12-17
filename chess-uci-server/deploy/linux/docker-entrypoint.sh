#!/bin/sh
# Sets up the server in the data volume and runs it.
#   CONNECT         lan (default) or relay
#   RELAY_HOST      with CONNECT=relay: your relay server
#   ADVERTISE_HOST  address of the computer this container runs on
set -e

if [ -f /app/config.json ]; then
    # A configuration mounted by the user is used as it is
    cd /app
    exec python /app/chess.py "$@"
fi

cd /app/data
ln -sf /app/chess.py chess.py               # chess.py works where it is called
[ -e engines ] || ln -s /app/engines engines
python chess.py up --yes --no-start \
    ${CONNECT:+--connect "$CONNECT"} \
    ${RELAY_HOST:+--relay-host "$RELAY_HOST"} \
    ${ADVERTISE_HOST:+--advertise "$ADVERTISE_HOST"}
exec python chess.py "$@"
