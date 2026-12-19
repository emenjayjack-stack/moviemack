# 4KHDHub CloudStream Plugin

CloudStream provider for `https://4khdhub.lol/` — browse and search movies and series, then resolve HubCloud streams through the `greenmotors.club` mediator chain.

This repository is built locally and published to the `main` branch without GitHub Actions.

## Build and publish locally

Requirements: JDK 17 and Android SDK with platform 36 + build-tools 36.

Run from PowerShell:

```powershell
.\publish-local.ps1 -Owner <github-username> -Repo <repo-name>
```

The script:

1. Builds `FourKHdHub/build/FourKHdHub.cs3`
2. Generates `build/plugins.json`
3. Copies `FourKHdHub.cs3` and `plugins.json` to the repository root
4. Writes `repo.json` with the correct raw GitHub URLs

Then commit and push the generated files:

```powershell
git add repo.json plugins.json FourKHdHub.cs3
git commit -m "Publish plugin build"
git push
```

## Install in CloudStream

1. Add the repository URL in CloudStream:

```text
https://raw.githubusercontent.com/<owner>/<repo>/main/repo.json
```

2. Open **Settings → Providers → Repositories → Add repository**
3. Paste the URL and save
4. Open the repository and install **4KHDHub**

## Provider details

- Main page rows: Latest Releases, Latest Movies, Latest Series, Hindi Movies, Hindi Series, Netflix, Anime.
- Search uses `/?s=<query>` with pagination at `/page/<n>/?s=<query>`.
- Movie pages expose each quality/download item; series pages deduplicate episodes across quality groups and sort them by season/episode.
- Stream resolution: `greenmotors.club/?id=...` → encoded token decode (Base64 → Base64 → ROT13 → Base64 → JSON `o` → Base64) → `hubcloud.mov/drive/...` → `gamerxyt.com/hubcloud.php?...` → direct file server links.
- HubDrive targets are skipped because they require login / return "File not found".
- `files.fbxxcdn.workers.dev` links can hit Cloudflare quota errors; newer files resolve to R2/FSL links, and every available server anchor on the gamerxyt page is emitted as a separate stream.
