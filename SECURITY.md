# Security policy

## Supported versions

Security fixes are made for the latest release.

## Reporting a vulnerability

Please do not open a public issue for a security problem. Use GitHub's private reporting instead: open the repository's **Security** tab and choose **Report a vulnerability**.

Include what you found, how to reproduce it, and which version and Android release you used. You can expect an acknowledgement within a few days. This is a one-person project, so fixes are made on a best-effort basis.

## Scope

Areas that handle untrusted input are of most interest:

- Opening `.cnp` project files and imported audio.
- The plugin interface: how Concerto detects, trusts and exchanges audio with plugin apps (see [PLUGINS.md](PLUGINS.md)).
- The read-only content provider used to send audio to plugins.

Concerto has no account system or server, and it sends no data over the network.
