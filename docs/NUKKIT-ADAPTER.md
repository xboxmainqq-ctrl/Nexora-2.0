# NEXORA Nukkit-MOT Adapter

## Purpose

This module is the server-facing entry point. It keeps Nukkit-MOT integration
separate from the platform-independent NEXORA API and feature modules.

## Build

The adapter uses the published Nukkit-MOT release API as a compile-only
dependency:

- `com.nukkit-mot:nukkit-mot:1.26.70-R1`
- Java 21
- The server provides Nukkit-MOT at runtime; the API is not bundled.

The Nukkit-MOT documentation currently lists support for Bedrock clients
from 1.1 through 1.26.70, with the minimum protocol configurable. Confirm the
server's configured protocol range against the exact client version before
deployment.

## Output

The `:nexora-nukkit:jar` task creates a single plugin jar named
`NEXORA-0.1.0-SNAPSHOT.jar`. It includes NEXORA project modules and runtime
libraries such as SQLite, while excluding the Nukkit-MOT API.

Install the jar into the server's `plugins` directory. This is an initial
Foundation bootstrap only: gameplay systems, commands, events, and GRIFF
mechanics are not implemented by this adapter yet.

## Lifecycle

- `onEnable`: create the plugin data directory, initialize SQLite, create
  the module context, and enable the module manager.
- `onDisable`: disable modules and close the database service.

A real server smoke test is still required before calling this adapter
production-ready.
