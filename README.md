# CloudStream Plugins

Personal CloudStream provider repository. Built locally and published to `main` — no GitHub Actions, no bot pushes.

## Repository layout

- `FourKHdHub/` — provider source
- `publish-local.ps1` — local build script (regenerates the three files below)
- `FourKHdHub.cs3`, `plugins.json`, `repo.json` — published build artifacts (generated)

## Build locally

Requirements: JDK 17 and Android SDK with platform 36 + build-tools 36.

```powershell
.\publish-local.ps1 -Owner emenjaypro -Repo cloudstream-repo
```

The script builds the plugin, copies the `.cs3` and `plugins.json` to the repo root, and writes `repo.json`.

## Install in CloudStream

1. Open **Settings → Providers → Repositories → Add repository**
2. Paste:

```text
https://raw.githubusercontent.com/emenjaypro/cloudstream-repo/main/repo.json
```

3. Save, open the repository, install **FourKHdHub**
