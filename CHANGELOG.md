# Changelog

All notable changes to OpenPhoneUse are listed here, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). The Android package id is `com.phoneuse`.

## [Unreleased]

- The repository is independent now: every URL points at `jayme-maker/nungil`, the APK ships as `Nungil.apk`, and the upstream credit lives only in LICENSE (v0.19.4-repo).
- The reads go text-first: screen content defaults to 글자만 — the tree without the capture — and the model decides when the visual is the answer: get_screen's screenshot:true (or the screenshot tool) captures one shot past the setting, every text-only read ends with the one line that reminds it of the ask, the prompt and the served specs say so, and a saved 전부 still sends every shot (v0.16-model-vision).
- The desktop wears the phone's model sheet: the tokens, the controls, the icons, the language and the sheet itself move to a `shared/` source set that `:app` and `:desktop` both compile — the packages stay put, the Android pieces leave as parameters (`onManageUsage`, the mono family) — and the desktop window, titled PhoneUse and dark with the system, is the real ModelSheet with its model list, segments and switches, and a shot mode renders it offscreen to a PNG (v0.15-desktop-app).
- The work view's folded summary carries the chips a run leaves behind: the control speed — 속도 · 보통, a tap walking fast, normal and slow into the same setting the settings screen and the runs share — the failed step's own line on a 다시 시도 chip a tap sends back down the steer path, and one line saying the dots and rings on the screen are where the agent touched; the thumbnail keeps the last touch as a blue dot with a white rim, mapped through the crop (v0.14.1-click-ux).
- The whole app wears iOS: both palettes move to the iPhone's — grouped-grey background, white surfaces, the blue accent with its soft fills, red danger, green switches under a white knob, grey segmented tracks with white capsules — buttons and titles a step bolder, cards and sheets at 16dp corners, the scrim lighter, and the dock, touch marks, widgets, previews and notification accent all follow the tokens (v0.14-ios-ui).
- The model menu carries the ccswitch slugs by hand: OpenAI-compatible mode offers the eighteen ids the ccswitch proxy serves — the bench model `nvidia/nemotron-3.5-super-vl-120b-a12b` and the three P100 servers' ids among them — because the proxy's `/v1/models` answers under `models`, not OpenAI's `data`, so the app's own listing never sees them; the custom-id field still takes anything else (v0.11-models).
- Our build opens http: the ccswitch presets (the emulator's `10.0.2.2`, the LAN's `192.168.1.217`) and the LAN hosts behind the proxy (`192.168.1.161`, `192.168.1.105`, `192.168.1.162`) pass the cleartext gate in both `CompatibleEndpoints` and the network security config, so a real phone on the LAN can reach the proxy and the P100 servers over plain http — and a `DEBUG_BASE_URL` broadcast now sets the server for the next runs the way `DEBUG_MODEL` sets the model (v0.11-models).
- The bench calls a run stalled only after 600 silent seconds: the reasoning model thinks for minutes, and three 300s stalls fired mid-thought while the app sat healthy and the proxy answered other slugs in seconds (v0.11-models).
- The served get_screen traces the session: the envelope carries the foreground app, the window chain (app/system, with the elements shown from each) and the session's snapshot segments — one per fresh read, its id, its ms since the first, and its change against the one before — additive over the snapshot's own keys, and the tool's description says so (v0.10-surfaces).
- The served screen is the app's own tree: the served get_screen reads every window, own included, so the served tree is the app's screen — the app and its windows, not the status bar's five nodes — while the model's own read skips its app's windows as before (v0.10-surfaces).
- The toggle's tap keeps its state: the serve in flight owns the surface, so the collector's re-entry does not stop or restart the live server or rebind over it — the flag stays on and the port serves, and off during the flight cancels it, pinned by tests (v0.10-surfaces).
- The toggle proven on a device too: over adb on an emulator with no broadcast in sight, the **Phone surface** switch in Settings → Phone control serves the five tools on the loopback port — the switch flips in the UI tree, logcat says `serving on port 9000`, `tools/list` answers the five tools and `get_screen` answers with its text block and the shot as an image block — and tapping it back leaves the port gone and the curl with nothing, the forward still there (v0.9.2-device).
- The served screen carries the shot too: every call the surface answers ends with the screenshot the run took, as an image block in base64 after the text — the image has a cap of its own (about 750 KB), and one over it is left out whole, never cut, while the text keeps its 20,000-char cut; the served content follows the settings' screen-content flag like the model's own run, and every served call is measured to logcat (v0.9.1-image).
- The surface turns on from the app too: **Phone surface** in Settings → Phone control toggles the same flag the DEBUG_MCP broadcasts move — on serves the five tools on the loopback port, off stops them, a run or a card still refuses and the switch flips back, and a send, a delete or a password field still asks on the card; both doors leave one state, pinned by a test (v0.9-settings).
- The diff and the drill run on a device too: over adb on an emulator, `get_screen` diffs the Settings screen against the home snapshot taken a moment before — added, gone and moved lines each keep their ref — shows one ref's subtree with its lines as they are, and a ref from a gone snapshot refuses with STALE_REF, not_delivered/safe, before the screen is touched (v0.8.1-device).
- The resilience catalog: a tool-by-action table of what delivery means — not_delivered / delivery_uncertain / delivered_unverified / delivered_verified over retry safe/unsafe/unknown — in DESIGN.md and the skill text, pinned by a test against the served specs' own dispositions (v0.8-resilience).
- get_screen takes two more props: `since` appends the lines that changed since an earlier snapshot — added (+), gone (-), moved (~), each with its ref — and `root` shows one element's subtree with the lines as they are; the envelope and the line format stay additive, the served surface serves them, and a gone snapshot or a bad root refuses with the screen it judged (v0.7-diff-drill).
- The skill text ships in the repo: `skills/phone-use/SKILL.md` tells an outside agent how to drive the phone surface — snapshot, ref (@s1:e3), act, re-read to verify; the envelope's ok/code/suggestion/recovery/disposition; stale and ambiguous refusals; the gate card; the five tools and their ref prop — with the app's version (11/0.1.0) and its provenance on the lines, pinned by a test (v0.6-skills).
- The surface runs on a device too: on an emulator the phone serves its five tools over adb-forwarded HTTP, an ordinary curl client lists them and reads the screen with refs, and a gone ref is refused with STALE_REF, not_delivered/safe, before the screen is touched (v0.5.1-mcp-device).
- The phone serves its tools as an MCP server: `am broadcast -a com.phoneuse.DEBUG_MCP` (off with `DEBUG_MCP_STOP`) puts get_screen, tap, type_text, batch and wait on a loopback HTTP endpoint for outside agents — an MCP client speaks to it after `adb forward` — with the app's own tools underneath: the served specs are the model's specs untouched, a call runs through the same executor (envelope first, a gone ref refusing not_delivered/safe before the screen is touched, a send still asking the user on the overlay card), and a real client reading the phone's tools back is pinned by a test (v0.5-mcp).
- The phone runs it on a device: with the accessibility service on, an emulator answers a qualified ref over adb — `DEBUG_DUMP` ends every line with `@s1:e3` and `DEBUG_TAP` takes one — and driving the screen timeout that way moved `screen_off_timeout` from 30000 to 120000, while a gone or doubled ref refuses with its code and disposition before touching the screen. The app is 0.1.0 (11) (v0.4-works).
- The agent's screen lines end with a qualified ref (@s1:e3), and an action on one finds that element again on the live screen by its window, class and label: it follows the element when the numbers shift, and refuses with STALE_REF or AMBIGUOUS_TARGET — nothing sent, safe to retry — before it touches the screen. Every result the model reads now leads with a JSON envelope saying what ran, whether it was delivered, and whether retrying is safe (v0.3-snapshot-refs).
- The branch builds and tests green on this machine: the debug APK and the whole unit-test suite (v0.2-builds).
- DESIGN.md: the map from OpenPhoneUse to agent-desktop's computer-use discipline — what to bring, what the phone already has, the deltas and the gates (v0.1-design).
- Tap an action in a live or saved chat to see what the phone did. When OpenPhoneUse couldn't confirm the outcome it says so, and the assistant's own sentence about the following screen can appear below, marked "The assistant saw:". Link steps can name the intended action in plain language and show the destination's host. Volume steps name the control and show the level the phone reported. Each plan update appears where it happened among the steps. Expand it to see the checklist recorded at that point. (#36)
- Routes: a task that worked is saved as a route the next run can replay in one step, so a request done before (for example searching an app for articles about something) skips most model calls. Each step is found by its label on screen, and what you typed is kept as a blank to fill, never saved. A replay that gets stuck hands over to the agent, which finishes the task and learns the way again; a route that fails twice in a row is dropped. Routes are kept with the app tips, under the same memory switch, and never include steps that pay, send, delete or change settings.

- The agent no longer goes round in circles. When the same step on the same screen leads back to the same screen, the next result says so, and a third try is not run: the agent has to do something different, ask you, or stop. For example, tapping the home screen's page indicator back and forth while tidying folders.
- A tap the app reports as done but that changes nothing is touched once more for real, and a step that leaves the screen exactly as it was says "no visible change", so the agent stops repeating it. A step that only changes a number, like a quantity going up, counts as a change.
- The agent opens an app fresh only the first time in a task, checks results on the screen it is on instead of leaving and reopening, and asks when the screen cannot show which item you meant.

- The default model is GPT-6.2 Sol, in place of GPT-6.1 Terra, for the ChatGPT plan and an OpenAI API key. A model you picked yourself stays as it is; with **Auto**, the app moves to GPT-6.2 Sol.

- More AI providers under **Other (OpenAI-compatible)**: Cerebras, Fireworks, Kimi, Z.ai (GLM), Qwen, MiniMax, Hugging Face, NVIDIA, SambaNova, DeepInfra, Nebius, SiliconFlow, Cohere, Upstage and CLOVA Studio online, and vLLM, llama.cpp and Jan on the phone. Settings shows online services and servers on the phone as two groups.
- A server that refuses the usage request in the stream (CLOVA Studio, SambaNova) is asked again without it instead of failing.
- With Kimi, MiniMax and DeepSeek's thinking models, the model's reasoning goes back with its tool calls, which those servers require to continue a task.
- The send confirmation shows the whole message with its line breaks. Before, it cut the text after 60 characters, so a long message could not be checked before it went out. A message over 2,000 characters says how much more there is. (#39)
- The panel shown while the agent works can be folded to one line with the status and **Stop** (the arrow next to Stop), so the app underneath stays visible, in landscape above all. Tap the line to open it again. A confirmation or a question opens it by itself. (#18)
- Two benchmark tasks: setting a 5-minute timer (`set_timer`) and putting the media volume at half (`set_volume`). The graded suite now has 33 tasks. (#7, #8)
- With Ollama, a model that does not support thinking now answers instead of failing: the request is sent again without the reasoning setting. (#48)

## [0.0.10] - 2026-12-03

- The in-app microphone waits 6 seconds for your first word and through a pause, instead of stopping after a second or two. What you say before and after a pause becomes one message. Choose 3, 6 or 10 seconds under **Settings → Display and voice → Dictation wait time**. **Done** and **Cancel** end the wait at once. Where your words are sent without a tap (the voice sheet for the assistant, the tabletop voice button), the wait covers only the time before your first word, and the request goes out as soon as it did before. One tap keeps the microphone open for a minute at most. (#25)
- The microphone closes when the screen turns off while the voice sheet is listening, and when you leave the tabletop voice button while it is listening. Before, it stayed open until the speech service stopped by itself. (#25)

## [0.0.9] - 2026-12-02

- When Gemini, Grok or an OpenAI-compatible server refuses the API key, the message adds the server's own reason and the HTTP status, and says when no key was sent at all. The key is masked out of the reason. (#45)
- The default assistant shows its input and microphone as soon as the sheet opens. With “Talk right away” selected, the sheet listens at once when the phone is unlocked, microphone permission is granted and an in-app recognizer is available. Tap the text field to switch to typing; words already heard stay in the field. Turning the screen off stops the listening and keeps them the same way. “Ideas for this screen” stays the default. (#37)
- The microphone in the chat box works again after you have used the assistant's voice sheet. Before, it showed "No connection for voice input" on every tap until you sent a message or restarted the app. (#42)
- ChatGPT sign-in no longer fails when the phone blocks the app's network while the browser is in front. The app keeps trying for about 90 seconds, so returning to it finishes the sign-in. A network error now names its kind, and the browser page says to go back to the app. (#34)
- In a batch, the step right after a two-finger rotation or swipe checks screen capture again even when the screen looks unchanged, and a two-finger gesture makes one capture check before it starts instead of two.

## [0.0.8] - 2026-11-23

- Dictation in the floating panel fills its input so you can edit a follow-up before pressing Send. When the task ends, the chat keeps any unsent words from the panel. (#24, #23)
- Photos and files finish importing into the conversation where you attached them, even if you switch chats. (#24)
- The agent can adjust its finger spacing to rotate small objects, or swipe two fingers side by side to pan a canvas or tilt a 3D map. (#27, #26)
- When Android reports a failed display capture check, the agent withholds the screen and stops actions aimed at it, including in text-only mode and during a batch. A temporary failure prompts a fresh screen read. A failed retry on the same app produces a protection notice. (#31)
- **Enter a PIN during handoff.** A compact bar shows what the agent needs you to do and leaves room for the app’s keypad. Tap the instructions to read more, **Move** to uncover a control, or **Done, continue** when you finish. (#33, #32)
- **The app speaks English on phones not set to Korean.** Cards, routine messages, notification summaries, parcel and payment lines, permission notes, errors and the instructions sent to the model follow the app language. Before, many of them stayed in Korean. (#19, #20, #21, #22)
- **Voice input follows the device language by default.** Before, it always listened for Korean, so speech in other languages came out as Korean text. You can still pick a language under **Speak by voice**. (#35)
- **Notifications are understood by the model.** Payments, parcels and replies are read from notification text by your model instead of fixed patterns, which works across apps and languages and checks amounts against the original text. It runs in the background and is on by default. A first-run notice explains it, and **Analyze notification content** in Settings turns it off. Requests appear in Usage as Notification analysis.
- The routine card keeps the place line and map inside their space, the trash card no longer crashes on a very large count, and the notification digest uses the singular for one item.

## [0.0.7] - 2026-11-15

- **Any OpenAI-compatible server.** A new "Other" provider takes a base URL and an API key. Presets fill in OpenRouter, Groq, Mistral, Together, DeepSeek, Ollama and LM Studio, or you can enter any server that speaks Chat Completions, then pick a model from the list it offers. A local server may need no key. The model must support tool calling. Plain http works only for a server on the phone itself; anything else needs https.
- **Routines follow the app language.** The message a routine sends when it starts on its own used Korean for its fixed lines, so an English phone saw Korean at the start and end of the routine's conversation. Those lines now follow the app language.
- **Choose how soon a routine may run again.** Routines that start on a place, a notification, a device or a calendar event have a "Run again after" choice: every time, 5 minutes, 15 minutes, 1 hour or once a day. Before, it was always one hour. Running a routine by hand with "Run now" no longer starts the wait. A routine that starts on a notification or a device and calls the model still waits at least 5 minutes, so a busy app cannot start runs back to back.

## [0.0.6] - 2026-11-13

- **No texts, calls, call log or contacts permissions.** Galaxy phones refused to install the app as a suspected phishing app ("악성 앱으로 의심"), and those permissions next to accessibility are what phishing apps ask for. The APK now leaves them out. Calls, texts and contacts go through the phone's own Phone, Messages and Contacts apps on screen, and the `call`, `send_sms`, `sms_search`, `find_contact`, `recent_calls` and `add_contact` tools are offered only in a build that declares those permissions.

## [0.0.5] - 2026-11-13

- **An even smaller download.** The APK is about 6 MB. R8 now also shrinks the Anthropic SDK, using the rules the SDK ships for it; Claude requests, streamed replies, thinking and tool calls were checked on a shrunk build.

## [0.0.4] - 2026-11-12

- **A smaller download.** The APK is about 13 MB instead of 75 MB. Release builds are now shrunk with R8 and their code is stored compressed. Nothing changes in what the app does.

## [0.0.3] - 2026-11-11

- **The default model follows new releases.** The model sheet has an "Auto · always the newest" choice at the top. While it is on, the default moves to the highest-numbered model of the same family in your provider's own list (for example GPT-6.1 Terra to GPT-6.2 Terra), and the lighter model used for routine steps follows the same way. Tiers, previews and dated snapshots never replace one another. Picking a model by hand keeps it until you choose Auto again. With an OpenAI key, the list now shows only chat models.
- **Updated libraries.** Jetpack Compose, the Android Gradle Plugin 9.5, Kotlin 2.4.21, OkHttp 5 and the Anthropic SDK 3.6 are updated, and the app now compiles against Android 37. It still targets Android 36, so nothing changes in how it behaves on your phone.

## [0.0.2] - 2026-11-11

- **A calmer look.** The side-button sheet rises from the bottom with a plain shadow instead of a blue glow, shows three suggestions for the screen, and has one button that is the mic while the box is empty and send once you type. "Continue" is a text toggle at the top. The six home-screen widgets are redrawn, and the widget list now shows what each one looks like. Accents are down to one orange: the blue edge glow, purple memory and security cards, amber payment cards and green checks are gone. The other screens are unchanged.
- **The basics, done directly.** Calls, texts, alarms and timers no longer go through the screen. A new `call` tool calls a number or a contact by name. `send_sms` takes a name too and no longer shows a draft card before its confirmation. `set_alarm` takes repeat days, and a new `set_timer` starts a countdown. Each has its own confirmation card; a call, alarm or timer you asked for in your own message goes ahead without it, and so does a contact whose name and number you typed yourself. More direct tools: `flashlight`, `set_volume` (with ringer mode), `media_control`, `device_status`, `recent_calls` and `add_contact`. The app asks for the phone-call, call-log and write-contacts permissions when these are first used, and silent mode needs Do Not Disturb access. An alarm or timer the app could not check afterwards is reported as requested, not as set.
- **Tidying a large folder.** A new `move_files` tool moves every file matching a name pattern in one call, `list_dir` pages through long folders and counts what they hold by type, and the agent now sorts a folder by kind instead of asking for a scope. Before, a Download folder with hundreds of files ended in "please narrow it down". File steps also show plain words instead of tool names.
- **Back to the chat after a task.** A run that worked inside another app now returns to the chat when it ends, unless media is playing or a call is active. Before, a finished game, a filled form or a photo could leave you in that app.
- **What leaves the phone, stated correctly.** The READMEs and landing page now list what a task can send to the model provider and to OpenStreetMap, and the routine map credits OpenStreetMap.
- **Open-source licences in the app.** Settings → About lists every bundled library and its licence, generated at build time. The sign-in notice now says routines can use your plan in the background. The install notes explain the Google Play Protect warnings.

## [0.0.1] - 2026-11-04

First release.

- **Operates the phone like a person.** The agent reads each screen through Android's accessibility service, as an element list and a numbered screenshot, then taps, types, scrolls and moves between apps. It runs on the phone, with no PC, ADB or root.
- **Your choice of model.** Sign in with a ChatGPT plan, or use an OpenAI, Claude, Grok or Gemini API key. GPT-6.1 Terra with fast mode is the default.
- **Asks before it matters.** Money and security actions always ask first, and bulk or permanent deletes do too. The model never types passwords, and keys stay in the Android Keystore.
- **A full chat app.** Memory, web search with sources, voice input, routines, a Today brief, home-screen widgets and notifications that can act.
- **Plan limits handled honestly.** A ChatGPT plan sign-in reports no usage data, so the app links to "Manage usage" in ChatGPT settings. After a usage limit, automatic requests stop for an hour while what you type still goes through.
- **Benchmark suite** in `bench/`, with graded rubrics, blind judge packets and a score report.

Anyone with an earlier test build must uninstall it first: those were signed with a different key and carry a higher version code.

[0.0.3]: https://github.com/jayme-maker/nungil/releases/tag/v0.0.3
[0.0.2]: https://github.com/jayme-maker/nungil/releases/tag/v0.0.2
[0.0.1]: https://github.com/jayme-maker/nungil/releases/tag/v0.0.1
