# AutoLang security notes

## Runtime scope

AutoLang is a client-side Minecraft Fabric mod.

- No process creation, shell execution, script evaluation, dynamic class loading, remote code loading, updater, telemetry, ads, or analytics.
- No access to browser profiles, cookies, Minecraft account credentials, or unrelated user files.
- Configuration is read and written only under the Fabric config directory.
- Configuration loading is limited to 8 KiB and rejects a symbolic-link config file.
- Configuration writes use a temporary file and atomic replacement where supported.
- POSIX config permissions are restricted to the current owner where supported.

## Network and privacy

- Player chat text selected for translation is sent to the official OpenAI HTTPS endpoint.
- The API destination is fixed to `https://api.openai.com/v1/chat/completions`. Custom endpoints are disabled to prevent API-key exfiltration.
- HTTPS is mandatory; redirects, URL credentials, alternate hosts, ports, paths, query strings, and fragments are rejected.
- Server/system messages are not sent by default. Users must explicitly enable this in the in-game settings.
- Requests have connection/read timeouts, bounded queues, bounded input, and a 16 KiB response limit.
- Remote error response bodies are not displayed or logged.
- Translation requests necessarily disclose the selected chat text and API key to OpenAI.

## API key storage limitation

The API key is stored in `config/autolang.json` so it survives restarts. This is plaintext storage, not encryption. File permissions are restricted on POSIX systems where supported, but local administrator/root accounts and other processes running as the same user may still read it. Do not use a key with broader privileges or spending limits than necessary. Remove the key from the settings and revoke it at the provider if the device or config file may have been exposed.

## Dependencies

Runtime code uses Java SE APIs for networking, JSON parsing/encoding, files, collections, concurrency, and logging. Minecraft, Fabric Loader, and Fabric API are required platform APIs. No Gson, Mod Menu, OkHttp, Apache HttpClient, SLF4J, or LWJGL classes are directly imported or bundled.

Gradle, Fabric Loom, and GitHub Actions are build infrastructure, not runtime dependencies.

## Build verification

CI builds on Java 17 and 21, runs the built-in JSON tests, audits JAR entries, checks source imports, and publishes SHA-256 checksums and a JAR content manifest.

A successful build and checksum establish reproducibility/integrity for that artifact, not a malware certification or digital signature. CI dependencies and the upstream Minecraft/Fabric toolchain remain part of the software supply chain.
