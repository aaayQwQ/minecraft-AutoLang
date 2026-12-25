# AutoLang security notes

## Runtime scope

AutoLang is a client-side Minecraft Fabric mod.

- No process creation, shell execution, script evaluation, dynamic class loading, remote code loading, updater, telemetry, ads, or analytics.
- No access to browser profiles, cookies, Minecraft account credentials, or unrelated user files.
- Settings are stored as plain-text JSON at Fabric's standard config path: `<Minecraft game directory>/config/autolang.json`.
- The file is limited to 8 KiB. Writes use a temporary file and atomic replacement where supported.
- POSIX file permissions are restricted to the current owner where supported. This is not encryption.
- Config saves try atomic replacement first and fall back to normal replacement on Windows/filesystems that reject atomic moves. A failed save is reported in the settings screen and log.

## Message selection and privacy

- Player chat translation and server/system message translation have separate in-game switches.
- Player chat translation defaults to enabled. Server/system message translation defaults to disabled.
- Only messages selected by those switches are sent to the configured API.
- The API provider receives the submitted message text and the API key. Do not configure an endpoint you do not trust.

## Network controls

- The API URL is configurable for OpenAI-compatible services.
- HTTPS is mandatory. URL credentials, query strings and fragments are rejected.
- HTTP redirects are disabled so the API key is not automatically forwarded to another destination.
- The API key is sent in the HTTPS Authorization header and is stored in plain text in `autolang.json`, as requested.
- One worker thread is used. The queue holds at most three waiting requests.
- At most eight unique requests may be queued per rolling minute, with at least three seconds between accepted requests.
- Duplicate pending messages are coalesced. The in-memory translation cache is limited to 128 entries.
- Input is limited to 350 characters, output to 1,200 characters, and the HTTP response to 16 KiB.
- Connect and read timeouts are eight and twelve seconds.
- Remote API error bodies are not displayed or written to logs.

## Dependencies

Runtime code uses Java SE APIs for networking, JSON parsing/encoding, files, collections, concurrency, and logging. Minecraft, Fabric Loader, and Fabric API are required platform APIs. No Gson, Mod Menu, OkHttp, Apache HttpClient, SLF4J, or LWJGL classes are directly imported or bundled.

Gradle, Fabric Loom, and GitHub Actions are build infrastructure, not runtime dependencies.

## Build verification

CI builds on Java 17 and 21, runs the built-in JSON tests, audits JAR entries, checks source imports, and publishes SHA-256 checksums and a JAR content manifest.

A successful build and checksum establish artifact integrity, not malware certification or a digital signature. CI dependencies and the upstream Minecraft/Fabric toolchain remain part of the software supply chain.
