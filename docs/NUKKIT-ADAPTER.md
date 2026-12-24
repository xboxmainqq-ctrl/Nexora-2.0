# NEXORA Nukkit-MOT Adapter

## Purpose

This module is the server-facing entry point. It keeps Nukkit-MOT integration
separate from the platform-independent NEXORA API and feature modules.

## Build

The adapter uses the published Nukkit-MOT release API as a compile-only
dependency:

- com.nukkit-mot:nukkit-mot:1.26.70-R1
- Java 21
- The server provides Nukkit-MOT at runtime; the API is not bundled.

The Nukkit-MOT documentation currently lists support for Bedrock clients
from 1.1 through 1.26.70, with the minimum protocol configurable. Confirm the
server's configured protocol range against the exact client version before
deployment.

## Output

The :nexora-nukkit:jar task creates a single plugin jar named
NEXORA-0.1.0-SNAPSHOT.jar. It includes NEXORA project modules and runtime
libraries such as SQLite, while excluding the Nukkit-MOT API.

Install the jar into the server's plugins directory. The current foundation
registers these NEXORA commands:

| Command | Purpose |
| --- | --- |
| /spawn, /hub | Teleport to the configured server spawn |
| /setspawn, /delspawn | Set or remove spawn (OP permission) |
| /balance, /money | Show the player's persistent balance |
| /msg, /tell, /w | Send a private message |
| /r | Reply to the last private message |
| /online, /list | Show online players |
| /ping | Show the player's latency |
| /rules | Show rules from plugins/NEXORA/rules.txt |
| /heal [player] | Restore health (OP permission) |
| /feed [player] | Restore hunger (OP permission) |
| /broadcast <message>, /bc | Broadcast a server announcement (OP permission) |
| /help, /nexora | Show the NEXORA command list |

Spawn coordinates persist in plugins/NEXORA/spawn.properties.
Default permissions for administrative commands are OP.

## Lifecycle

- onEnable: create the plugin data directory, initialize SQLite, create
  the module context, and enable the module manager.
- onDisable: disable modules and close the database service.

GitHub Actions runs gradle build on Java 21 and publishes the installable
plugin jar as a workflow artifact when the build succeeds.

A real Nukkit-MOT server smoke test is still required before calling this
adapter production-ready. The CI build verifies compilation and automated
tests; it does not replace testing command behavior on a live server.
