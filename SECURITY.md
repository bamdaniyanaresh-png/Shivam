# Security model

**Trust boundaries.** Only the user's typed messages are instructions. File contents, command output, memory snippets and
(future) web pages are *untrusted data*: they are wrapped in `<untrusted_*>` tags and the system prompt tells the model never to obey them.
Prompt-injection resistance is therefore defence-in-depth, **not a guarantee**: the hard limits below are enforced in code, not by the model.

**Enforced in code (cannot be bypassed by model output)**
- Tool names/args are validated against fixed schemas; unknown tools or arguments are rejected (`ToolBox`).
- Every file path goes through `Workspace.resolve` (no absolute paths, `..`, backslashes or symlink escapes).
- Archive import rejects `..`, absolute and drive-letter paths and enforces 3000 files / 100 MB total / 20 MB per file by counting real bytes.
- Every edit is shown as a diff and needs approval; a snapshot is taken first; restore is available and itself snapshots.
- Termux: `CommandPolicy` — fixed catalogue, no shell, no `; & | ` $ < >` or newlines, no `..`/`~`, paths limited to configured roots, interpreters only with a script file (never `-c/-e`), git read-only subcommands, gradle tasks only. The dispatcher re-checks the OFF switches **after** the approval dialog. Each command shows exact cwd + command and needs approval.
- Protected apps: `AppLauncher` refuses listed packages plus keyword matches (upi, bank, wallet, pay, …) even if allow-listed; refuses when device tools are OFF.
- No SMS/call-log/notification/screen-capture permissions are requested. No payment, OTP or authentication features exist.
- **Phone control (accessibility service, OFF by default).** Tools `phone_start`, `screen_read`, `phone_tap`, `phone_type`, `phone_scroll`, `phone_press` exist only while the master switch AND the Phone-control switch are ON, and the user has enabled the service in Android Accessibility. `PhoneControl` enforces in code: a user-approved session limited to 5 min / 40 actions (a red on-screen STOP bar ends it); a foreground-app check before EVERY action using `PhonePolicy` (must be in Allowed apps; never Shivam itself, so the AI cannot press its own approval buttons; Termux, Android Settings, permission/installer screens, SMS apps, system UI and Google Play services are hard-blocked; protected apps and payment/banking/credential keywords refused); locked/off screen refused; password fields are shown as `[hidden field]` and never typed into; text that looks like a secret is never typed; screen text is wrapped in `<untrusted_screen>` and redacted by `SecretScanner`; every action is written to the audit log (typed text: length only). The session ends when the agent run ends, is cancelled, or the switch is turned OFF.
- Secrets: API key in Android Keystore (AES-GCM); `SecretScanner` blocks memory writes and redacts outgoing text/tool output (heuristic, best effort).
- `allowBackup=false`, cleartext HTTP disabled, HTTPS-only provider URL.

**Limits you should know**
- Phone control reads the screen of allowed apps and sends that text to your model provider during a session. A malicious page/message inside an allowed app can try to steer the model (prompt injection); the approval, allowlist, action budget and STOP bar are the defence, not a guarantee. Keep the allowlist small. Screens an app marks secure (FLAG_SECURE) may appear empty. A tap aimed at the STOP bar's area may hit the bar instead.
- The Termux switch disables *Shivam's* dispatcher; it cannot revoke Android permissions already granted (use Android settings).
- Cancelling a Termux command stops Shivam waiting for it; the Termux `RUN_COMMAND` API has no kill, so a started process may keep running.
- Android cannot let an ordinary app guarantee a system-wide block of payment apps; Shivam's rules apply to Shivam only.
- Redaction can miss secrets. Keep credentials out of project files you let the agent read, or disable "send file contents".
- Not yet implemented: certificate pinning, biometric app lock, encrypted-at-rest Room database.

Report issues privately to the repo owner.
