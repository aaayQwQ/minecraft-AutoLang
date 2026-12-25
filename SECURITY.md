# AutoLang security notes

## Runtime behavior

AutoLang is a client-side Minecraft Fabric mod.

- It does not launch processes or execute shell commands.
- It does not download or install updates.
- It does not read browser data, cookies, game accounts, or other files.
- It reads and writes only the AutoLang settings file at `config/autolang.json`.
- It does not contain analytics, telemetry, advertisements, or remote code loading.
- It does not contact a hard-coded tracking server.

## Network behavior

For incoming player chat and normal server chat messages, AutoLang sends the message text to the HTTPS API endpoint configured by the user. The request uses the API key entered by the user.

The default endpoint is the OpenAI Chat Completions endpoint. A custom endpoint is allowed for OpenAI-compatible services, but the user must trust that service because it receives the submitted chat text and API key.

AutoLang rejects non-HTTPS endpoints and disables HTTP redirects so the API key is not forwarded to a redirect destination.

## Dependencies

The runtime uses Java SE APIs for HTTP, JSON parsing/encoding, files, collections, concurrency, and logging.

The only required game-platform APIs are Minecraft, Fabric Loader, and Fabric API. No Gson, Mod Menu, OkHttp, Apache HttpClient, SLF4J, or LWJGL classes are bundled or directly imported by AutoLang.

Fabric Loom and Gradle are build tools only; they are not included in the mod JAR.

## Artifact verification

GitHub Actions lists the JAR contents, rejects known third-party package namespaces, runs the built-in JSON smoke tests, and publishes a SHA-256 checksum with the JAR.

A checksum confirms that a downloaded file matches the artifact produced by that workflow. It is not a malware scan or a digital signature.
