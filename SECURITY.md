# Security policy

## Reporting a vulnerability

Please report security problems privately, not in a public issue:
[report a vulnerability](https://github.com/vidar808/pawncraft/security/advisories/new).

Include what an attacker can do, the affected part (app, chess server or relay) and its
version, and the steps to reproduce it.

## Supported versions

Fixes go into the latest version on `master` and the next release. Older releases are not
updated.

## What matters most here

- The chess server runs engines for clients on the network. A client must not be able to
  reach files or run commands on the server, and no client may connect without the access
  you configured.
- The app stores access tokens for chess servers and optionally for Lichess.
- The relay forwards connections between a server and an app. It must not be able to read
  them when TLS is on.
