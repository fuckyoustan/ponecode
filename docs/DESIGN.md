# Ponecode UI direction

Reading this as: a compact local AI chat tool for developers on Android, in a paper-notebook editorial style, dial ENERGY 1 / RHYTHM 2 / MOTION 1.

## Identity

- **Palette**: warm paper (`#F3EEE4`), ink (`#1D1C19`), soft surface (`#FBF8F1`), muted ink (`#5C564B`), border (`#D6CEBF`), and one persimmon accent (`#A63A17`). Reason: the chat is the artifact, so the screen reads like a notebook margin plus a single stamp color for the active server and send action.
- **Typography**: serif (`FontFamily.Serif`) for titles, prose, and messages because long replies read better with book-like texture. Monospace (`FontFamily.Monospace`) only for operational data (server status, speaker labels, logs, buttons). Reason: separates conversation from machine state without turning the whole screen into a terminal.
- **Layout**: one column, fixed header with server status directly under the title, transcript in the middle, input dock attached to the bottom. Reason: status is a precondition for sending, so it sits between identity and conversation.
- **Message shape**: user messages are solid ink bubbles with an asymmetric corner (14dp, 14dp, 14dp, 4dp); assistant replies are unboxed prose with a small mono speaker label. Reason: visual weight follows authorship and avoids stacked cards.
- **Controls**: rectangular 10 to 12dp corners, text buttons in the header (Baru, Log, Atur), a filled accent Kirim button. Reason: no pill shapes, and every control names its action.
- **Empty state**: serif headline "Mau mengerjakan apa?" followed by what the app is doing and, when needed, what the user must configure. Reason: first screen explains the self-contained server rather than showing decoration.
- **Dial rationale**: ENERGY 1 because this is a working tool, not a landing page; RHYTHM 2 because header, status, empty state, chat, and input dock differ by role; MOTION 1 because only functional movement exists (scroll to newest message, dialog open, keyboard inset).

## Accessibility and states

- Text colors: Ink on Paper, Muted on Paper, White on Accent, Paper on Ink, and Error on Surface target WCAG AA.
- Send is disabled with a distinct border fill and label while the server is not ready or a reply is pending.
- Status is written out (`server lokal: ...`) so state never depends on the colored square alone.
- Log and Settings use standard dialogs with text close actions; the log dialog scrolls and follows the newest line.
- Settings groups model and agent choices before the API key, then puts `Konfigurasi OpenCode` behind a divider because importing a file replaces server config instead of editing one field. Saving writes the API key into `opencode.json` for the selected provider, and the field reloads that key when the model changes. Picker dialogs show loading, empty, and error states with `Muat ulang`; the selected agent is marked `Dipilih` in text so color is never the only signal.
- Touch targets use at least 44dp height for text actions and 56dp for the input and send row.

## Explicitly not used

No gradients, glows, glassmorphism, background grids, icon packs, capsule badges, fake terminal windows, fabricated stats, or template section layouts.
