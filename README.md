# Shivam — personal on-device-data AI coding assistant (Android)

Owner: **Naresh** · Copyright (c) 2026 Naresh · see `LICENSE` and `THIRD_PARTY_LICENSES.md` (Joyride, MIT).

Shivam is an **online-only** AI coding assistant. It talks to an OpenAI-compatible model API that **you** configure
(base URL, model, API key). All app data — chats, memory notes, imported project files, snapshots, audit log, API key —
stays on your phone. There is no Shivam server, no account and no analytics.

> Important honesty note: "data stays on device" applies to *storage*. To get answers, the text you type and any file
> snippets/command output the agent reads are **sent to your model provider** over HTTPS. Turn off
> *Settings → Allow file contents to be sent to the model* to stop project content from being included.

## What is included (see IMPLEMENTATION_STATUS.md for the exact list and gaps)
Chat (streaming, attachments, highlighting) · bounded tool-using agent · project workspace (import, editor with undo/redo, search,
snapshots + diff + restore, dependency map) · persistent memory with keyword + optional semantic search and summaries ·
web research (Brave/SearXNG, safe page fetch) · voice (push-to-talk + spoken replies) · Minecraft Bedrock Studio (templates,
validation, `.mcpack`/`.mcaddon`) · Device tools (Termux + app launcher, default OFF, approvals, audit log) ·
**Phone control** (new, default OFF): the AI can read and operate apps you allow, through an Android accessibility service.

## Needs from you
| Capability | Requires |
|---|---|
| Any AI answer | Internet + an API key for a provider with an OpenAI-compatible `/chat/completions` endpoint (usually a paid or quota-limited account) |
| Tool calling | Provider/model that supports `tools` (toggle in Settings if not) |
| Phone control | Enable *Shivam Controls* in Android Accessibility (on sideloaded installs first *Allow restricted settings* in App info), add apps to *Allowed apps*, turn **Phone control** ON (Device tab). Each session needs your approval |
| Termux commands | Termux installed, `allow-external-apps=true`, Android permission granted to Shivam, both switches ON |
| Semantic search | An embedding model on your provider (Settings) + tapping *Build semantic index* |
| Web research | A Brave Search API key or a SearXNG instance (Settings), switched ON |
| Voice | Microphone permission + an Android speech service (may use the internet) |
| Files, keyword memory search, Minecraft validation/export | Work without internet |

Offline/local models are **not included** (online-only by design).

## Build
See `BUILDING.md`. Short version: `bash scripts/termux-build.sh check` then `build`, or use the GitHub Actions workflow.

## Docs
`BUILDING.md` · `SECURITY.md` · `PRIVACY.md` · `IMPLEMENTATION_STATUS.md` · `docs/MANUAL_TEST_CHECKLIST.md` · `docs/DEPENDENCIES.md`


## Using Claude as the model
Shivam only needs an OpenAI-style `/chat/completions` endpoint. Anthropic offers one for the Claude API:
Settings -> Base URL `https://api.anthropic.com/v1` (HTTPS), your Claude Console API key, and a Claude model name
(for example `claude-sonnet-5-5`; check Anthropic's current model list). Tool calling and image input are supported through that
compatibility layer, which Anthropic describes as meant for testing; for long phone-control tasks watch your API usage.
A claude.ai chat subscription login cannot be used here, only a Console API key.

## Phone control (summary)
1. Android Settings > Accessibility > *Shivam Controls* ON. 2. Device tab: master switch ON, add app package ids under *Allowed apps*, Phone control ON.
3. Ask Shivam for a phone task. It calls `phone_start`; you approve a limited session (default 5 min / 40 actions). A red STOP bar stays on screen.
4. The AI loops `screen_read` -> one action -> `screen_read`. Blocked in code: Shivam itself, Termux, Android Settings, permission/installer screens,
SMS apps, notification shade, banking/payment/password apps, password fields. Details in SECURITY.md.
