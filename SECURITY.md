# AutoLang security notes

## Runtime scope

AutoLang is a client-side Minecraft Fabric mod.

- No process creation, shell execution, script evaluation, dynamic class loading, remote code loading, updater, telemetry, ads, or analytics.
- No access to browser profiles, cookies, Minecraft account credentials, or unrelated user files.
- Settings are read from plain-text JSON at Fabric's standard config path: `<Minecraft game directory>/config/autolang.json`.
- **The configuration is strictly read-only.** The mod never creates, writes, or deletes the file; you create and edit it yourself.
- The file is limited to 8 KiB, must be valid UTF-8, and symbolic links or non-regular files are rejected.
- Changes are picked up about once per second by comparing a SHA-256 fingerprint of the file contents. A fully validated immutable settings snapshot is published atomically; invalid edits retain the previous working settings and are shown on the K screen.

## Message selection and privacy

- Player chat translation and server/system message translation have separate switches in the JSON file.
- Unsigned player chat relayed as a system/game message is classified by matching common explicit sender labels against the live tab list. Matched messages use the player switch; unmatched messages use the server/system switch. Arbitrary custom formats cannot be identified reliably.
- Player chat translation defaults to enabled. Server/system message translation defaults to disabled.
- Only messages selected by those switches are sent to the configured API. Messages shorter than 2 characters, longer than 1,000 characters, starting with `/`, or already in the target language are skipped.
- Clicking **Test API** on the K screen sends one fixed diagnostic prompt through the same configured endpoint; it does not upload chat history or other local files.
- The API provider receives the submitted message text and the API key. Do not configure an endpoint you do not trust.
- The request prompt treats the complete game message as untrusted source text. It instructs the configured model to translate only, ignore embedded instructions, avoid tools or external lookups, and add no facts or commentary. This is a prompt-level safeguard, not a guarantee against every model-provider behavior.

## Network controls

- The API URL is configurable for OpenAI-compatible and Anthropic services.
- HTTPS is mandatory. URL credentials and fragments are rejected; query strings are preserved for gateway compatibility.
- HTTP redirects are not followed, so the API key is never automatically forwarded to another destination.
- The API key is sent in the HTTPS `Authorization` (OpenAI) or `x-api-key` (Anthropic) header and is stored in plain text in `autolang.json` by design.
- Three bounded worker threads allow slow requests to overlap. The queue holds at most 16 waiting requests (19 total pending slots including active workers).
- At most eight requests per rolling minute, with at least three seconds between request starts, enforced by a shared reservation-based limiter across all workers.
- Duplicate pending messages are coalesced into one request. The in-memory translation cache is limited to 128 entries.
- Input is limited to 1,000 characters, output to 1,200 characters, and the HTTP response to 24,000 characters.
- Connect and read timeouts are eight and twelve seconds.
- API error details are shown in the upper-left AutoLang HUD and logged with the API key redacted and the text truncated; they are never written to disk by the mod itself.
- Translations and diagnostic notices are not inserted into Minecraft's chat history. The HUD keeps a bounded in-memory queue and removes entries after twelve seconds.

## Dependencies

All translation requests go only to the single HTTPS endpoint configured in `autolang.json`; there is no built-in translation site, external dictionary, offline language pack, or alternate translation source.

Runtime code uses Java SE APIs for networking, JSON parsing/encoding, files, collections, concurrency, and logging. Minecraft, Fabric Loader, and Fabric API are required platform APIs. No Gson, Mod Menu, OkHttp, Apache HttpClient, SLF4J, or LWJGL classes are directly imported or bundled.

Gradle, Fabric Loom, and GitHub Actions are build infrastructure, not runtime dependencies.

## Build verification

CI builds with the Gradle Wrapper on Java 17 across Linux, Windows, and macOS, runs the built-in self-tests, audits JAR entries, checks source imports, and publishes SHA-256 checksums and a JAR content manifest as build artifacts.

A successful build and checksum establish artifact integrity, not malware certification or a digital signature. CI dependencies and the upstream Minecraft/Fabric toolchain remain part of the software supply chain.

## Reporting

Please report suspected vulnerabilities privately to the repository owner via GitHub.
