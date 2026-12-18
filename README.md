# 4KHDHub CloudStream Plugin

CloudStream provider for `https://4khdhub.lol/` — browse and search movies and series, then resolve HubCloud streams through the `greenmotors.club` mediator chain.

## Install in CloudStream

1. Push this repository to GitHub and let the **Build** workflow run once. It publishes `FourKHdHub.cs3` and `plugins.json` to the `builds` branch.
2. In CloudStream: **Settings → Providers → Repositories → Add repository**.
3. Enter the raw URL for your repo:

```text
https://raw.githubusercontent.com/<owner>/<repo>/builds/plugins.json
```

4. Open the repository and install **4KHDHub**.

## Build locally

Requirements: JDK 17 and Android SDK with platform 36 + build-tools 36.

```powershell
.\gradlew.bat make makePluginsJson
```

Outputs:

- `FourKHdHub/build/FourKHdHub.cs3` — installable plugin package
- `build/plugins.json` — repository index generated from the module metadata

## Provider details

- Main page rows: Latest Releases, Latest Movies, Latest Series, Hindi Movies, Hindi Series, Netflix, Anime.
- Search uses `/?s=<query>` with pagination at `/page/<n>/?s=<query>`.
- Movie pages expose each quality/download item; series pages deduplicate episodes across quality groups and sort them by season/episode.
- Stream resolution: `greenmotors.club/?id=...` → encoded token decode (Base64 → Base64 → ROT13 → Base64 → JSON `o` → Base64) → `hubcloud.mov/drive/...` → `gamerxyt.com/hubcloud.php?...` → direct file server links.
- HubDrive targets are skipped because they require login / return "File not found".
- `files.fbxxcdn.workers.dev` links can hit Cloudflare quota errors; newer files resolve to R2/FSL links, and every available server anchor on the gamerxyt page is emitted as a separate stream.
