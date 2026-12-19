# Privacy

Shivam is an Android app that connects to an AI provider chosen and configured by the user. It does not use a Shivam-operated backend.

## Data stored on your phone

The app stores its working data in Android app-private storage. This includes:

- Chats and memory notes
- Imported project files and search index
- Project snapshots
- Settings and audit logs
- Your API key, stored using Android Keystore-backed encryption

The app manifest disables Android backup and data transfer for this app.

## Data sent to your AI provider

When you use AI features, Shivam sends requests to the HTTPS API URL configured in Settings.

Depending on what you ask the app to do, requests may contain:

- Your message and relevant conversation history
- System instructions used by the app
- Results returned by enabled tools
- Project file snippets or command output, when file-content sharing is allowed

These requests are sent to your configured provider, not to a Shivam server. The provider's own privacy policy and data-handling terms apply.

Secret detection and redaction are best-effort. They may not catch every credential or sensitive value. Do not assume that information is always removed before a request is sent.

## Project files

The **Allow file contents to be sent to the model** setting controls whether project content can be included in AI requests.

When this setting is disabled, Shivam should not include project file contents in requests through that feature. Other information you type or explicitly provide to the AI may still be sent.

## Phone control

Phone control is disabled by default and requires Android Accessibility permission and user approval.

During an approved session, text visible in an allowed app may be read and sent to your configured AI provider as part of the tool results. Password fields are hidden by the app, and sensitive screens and apps are blocked by its security checks.

These protections are not a guarantee that every sensitive value will be detected. Do not use phone control on screens containing information you do not want to share with your provider.

## Other device features

Termux commands and app launching are optional and disabled until configured by the user. Actions are subject to the app's permission and approval checks.

## Network and third-party services

Shivam does not include its own account system, advertising or analytics service.

AI requests go to the provider you configure. If you enable services such as Brave Search or SearXNG, those services may also receive the search queries sent to them. Android speech services may have their own network and privacy behaviour.

## Your choices

You can:

- Choose which AI provider and API key to use.
- Turn off project file-content sharing.
- Disable phone control and other device tools.
- Remove chats, memory entries and projects from the app.
- Avoid sending sensitive information to the model.

## Offline use

Shivam is designed for online AI access. Without an internet connection, AI responses and online research are unavailable. Some local features, such as browsing local files, keyword memory search and Minecraft validation/export, can still work.
