# Shivam

An Android AI coding assistant by Naresh.

Shivam connects to an AI model through an OpenAI-compatible API. You provide the API URL, model name and API key in the app. There is no Shivam-hosted server or account system.

Your chats, project files, memory, snapshots and settings are stored locally on your phone. However, information used to generate AI responses may be sent to the model provider you configure. This can include your messages, relevant conversation history and tool results.

## Features

- AI chat with streaming responses and attachments
- Tool-using AI agent with permission checks
- Project workspace with file import, editing, search and undo/redo
- Project snapshots, diff and restore
- Persistent memory with keyword search and optional semantic search
- Web research using Brave Search or SearXNG
- Voice input and spoken responses
- Minecraft Bedrock Studio for templates, validation and `.mcpack` / `.mcaddon` export
- Termux commands and app launching, with approvals and audit logs
- Optional Android phone control through an accessibility service

Some features require additional setup. See `IMPLEMENTATION_STATUS.md` for the current implementation details and known limitations.

## Requirements

| Feature | Requirements |
|---|---|
| AI chat | Internet connection and an API key from a compatible provider |
| Tool calling | A model/provider that supports tool calling |
| Phone control | Android Accessibility permission, allowed apps and user approval |
| Termux commands | Termux installed and the required permissions and settings enabled |
| Semantic search | A compatible embedding model configured in Settings |
| Web research | Brave Search API key or a SearXNG instance |
| Voice | Microphone permission and an Android speech service |

Local file tools, keyword memory search and Minecraft validation/export can work without an internet connection. AI responses require an internet connection.

## Privacy

Shivam does not run its own backend. API requests go to the provider URL configured by the user.

The provider may receive messages, conversation context and information returned by enabled tools. File contents are only included when the relevant setting allows them. Secret detection and redaction are best-effort, so avoid keeping sensitive credentials in files that may be shared with the model.

Read [PRIVACY.md](PRIVACY.md) and [SECURITY.md](SECURITY.md) before enabling device features.

## Phone control

Phone control is disabled by default.

To use it:

1. Enable **Shivam Controls** in Android Settings → Accessibility.
2. Open the Device tab in Shivam and enable the required device settings.
3. Add the apps you want Shivam to access to the allowed-app list.
4. Enable Phone control.
5. When you request a phone task, approve the session before it starts.

A session is limited by time and action count, and a STOP control is displayed while it is active. Some apps and sensitive screens are blocked. See `SECURITY.md` for details.

## Build

Build instructions are available in [BUILDING.md](BUILDING.md).

For a Termux build, run:

```bash
bash scripts/termux-build.sh check
bash scripts/termux-build.sh build
```

You can also use the GitHub Actions workflow included in this repository.

## Documentation

- [Building](BUILDING.md)
- [Security](SECURITY.md)
- [Privacy](PRIVACY.md)
- [Implementation status](IMPLEMENTATION_STATUS.md)
- [Manual test checklist](docs/MANUAL_TEST_CHECKLIST.md)
- [Dependencies](docs/DEPENDENCIES.md)

## License

Shivam is released under the MIT License. See [LICENSE](LICENSE).

Third-party software notices and license information are listed in [NOTICE](NOTICE) and [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
