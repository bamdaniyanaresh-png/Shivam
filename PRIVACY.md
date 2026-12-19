# Privacy (actual behaviour)

- Stored only on this device (app-private storage): chats, memory notes, imported files, index, snapshots, audit log, settings, encrypted API key. Backups/transfer of this data are disabled in the manifest.
- Sent over the network: only requests to the HTTPS URL **you** configure, containing your messages, recent history (up to the context budget), the system prompt, and tool results the agent produced (file snippets, command output) — with secrets redacted best-effort. Nothing else leaves the device. No analytics, ads, crash reporting or accounts.
- Your provider's own privacy policy governs what it does with that data. Choose accordingly.
- Controls: *Allow file contents to be sent to the model* (Settings), per-project memory switch, delete memory/messages/projects, device tools OFF by default.
- Offline mode is intentionally not supported; without internet, Shivam's AI features are unavailable while local file tools, memory browsing and Minecraft validation/export still work.
- Phone control (OFF by default): while an approved session runs, the visible text of apps you allowed (password fields hidden, secrets redacted best-effort) is sent to your model provider as tool results. Nothing is read outside a session. SMS, notifications, banking/payment/password apps and Termux are never read.
