# Privacy Policy — Crocodyl

> **This is the working copy, not the hosted one.** The URL Play Console points at is
> **https://asystemofcells.com/crocodyl/privacy**. Keep the two in sync by hand.
> [OWNER: confirm the hosted page serves exactly this text before the store listing goes live.]
>
> The `<!-- Cnn: file:line -->` comments name the source line behind each statement about what the
> app does. They are invisible when the page is rendered, and `StoreClaimsTest` fails if a cited
> file or line no longer exists. When code changes, re-open the cited lines and update the text.

**Last updated: 23 December 2026** [OWNER: set the date on which the hosted copy goes live.]

Crocodyl is a training log and camera review for archery, fencing, Muay Thai and climbing, for Android (package `com.asoc.crocodyl`),
made by [OWNER: legal name and postal address of the data controller]. This policy says exactly
what the app does with data, including the four things that can move data off your phone, all of
which you start yourself.

## The short version

- **No accounts, no advertising, no analytics, no tracking and no crash reporting.** The app
  declares no library for any of them.
  <!-- C01: app-android/build.gradle.kts:196-266 -->
- **Your data lives on your phone**, in the app's own storage, and is excluded from Android cloud
  backup and device-to-device transfer.
  <!-- C02: app-android/src/main/AndroidManifest.xml:32-34; app-android/src/main/res/xml/backup_rules.xml:4; app-android/src/main/res/xml/data_extraction_rules.xml:5-26 -->
- **Data leaves your phone in four ways, and only because you ask:** a question to an online AI
  coach, a file you export or share, form answers you copy or send, and a mail you send to report an AI answer. With no API key
  entered, the app makes no network request at all.
  <!-- C03: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/HttpJson.kt:75; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:197-216; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:84; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SupportMail.kt:14-28 -->
- **Exports are signed, not encrypted.** Anyone who receives an export file can read it.
  <!-- C04: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:414-438 -->
- **One Google library inside the app contains a usage-statistics reporter. Crocodyl switches it
  off.** See "Third-party components" below.
  <!-- C05: app-android/build.gradle.kts:182-190; app-android/src/main/java/com/google/android/datatransport/runtime/TransportRuntime.java:45-51 -->

## The camera

Crocodyl watches you through the camera to estimate your pose.

- Every frame is analysed **on your phone**, in real time, by a pose model that is bundled inside
  the app. <!-- C06: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/PoseRecorder.kt:56-63,106 -->
- The model is never downloaded: it ships in the app, and the only network code in the app talks to
  the AI providers listed below. <!-- C07: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/PoseRecorder.kt:59,167; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/HttpJson.kt:75,127,187 -->
- Each frame is analysed and released. The analysis does not save camera frames.
  <!-- C08: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/PoseRecorder.kt:90-133 -->
- What is stored from the analysis is derived data: joint angles, timings and the scores computed
  from them, not imagery. <!-- C09: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/Entities.kt:63-70; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ArcheryAnalyzer.kt:27-37 -->
- **Raw video is off by default.** Only if you switch on "Keep raw video" in Settings → Capture does
  Crocodyl save what you film, in any sport, to a video file. <!-- C10: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppPrefs.kt:39; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:423-430; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CaptureScreen.kt:466-470 -->
- That file is written without sound to the app's private files, which other apps and a computer
  plugged into the phone cannot open.
  <!-- C11: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CaptureScreen.kt:481-491; app-android/src/main/AndroidManifest.xml:6-20 -->
- You choose how long clips are kept: forever (the default), 30 days or 7 days. Expired clips are
  removed the next time the training workspace opens. <!-- C12: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppPrefs.kt:40-42; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:431-440; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/SessionViewModel.kt:187-196 -->
- You can delete a clip yourself at any time, from the Review screen or in Settings → Capture, which lists every
  clip on the phone.
  <!-- C13: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ReviewScreen.kt:130; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/SessionViewModel.kt:538-547; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/Repository.kt:159-172 -->
- Raw video is never included in an export and is never sent to an AI provider.
  <!-- C14: core-wellness/src/main/kotlin/xyz/mdhv/formanalyser/wellness/Privacy.kt:30-31; core-exchange/src/main/kotlin/xyz/mdhv/formanalyser/exchange/ConsentFilter.kt:66-67; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:1105-1106; core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/PromptBuilder.kt:58-67 -->
- **Fencing, Muay Thai and climbing follow the same switch.** While it is off, filming them saves no
  picture and no video. The positions of your joints are held in memory while you film, turned into a
  few numbers (for example, how many lunges), and dropped. The numbers, and the video if you keep raw
  video, are saved only when you add them to the session. Discard them and the video is deleted.
  <!-- C81: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/PoseCamera.kt:36-41,109-134; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/sport/MovementReviewViewModel.kt:59-78,104-116; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/PoseFrameBuffer.kt:32-36 -->
- **Other people.** Crocodyl measures one body and does not recognise anyone. If someone else is in
  the picture, please ask them first, and for anyone under 18, a parent or guardian too.
- **End Scan** reads a photo of a target into memory so you can mark your arrows. Crocodyl does
  not save that photo and does not send it anywhere.
  <!-- C15: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/capture/EndScanCapture.kt:19-24; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/components/EndScanPhoto.kt:123-128 -->
- A **document photo** (for example a physio report) is taken with your device's camera app into a
  temporary file in Crocodyl's cache, encrypted into the document vault, and the temporary file is
  deleted afterwards. <!-- C16: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/InjuryPhysioScreens.kt:243-267; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/BodyViewModel.kt:311-314,331-356 -->

## What is stored on your phone

| What | Where and how | How you remove it |
|---|---|---|
| Your profile, sessions, per-shot features, scores, plans, check-ins, injuries, pain and physio logs, medication list, and mood, life-event and cycle logs | One local database, `form-analyser.db`, in the app's private storage. <!-- C17: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppDatabase.kt:90,156; core-wellness/src/main/kotlin/xyz/mdhv/formanalyser/wellness/Privacy.kt:23-67 --> | Delete items in the app (see below), or wipe everything. |
| Fencing, Muay Thai, climbing and practice sessions: times, bouts, touches, rounds, climbs and any names you give them, effort, your notes, and an opponent's name if you type one | The same database. A session under way is also kept in the app's settings file until you save or discard it. <!-- C67: core-session/src/main/kotlin/xyz/mdhv/crocodyl/session/SessionDocument.kt:11-24,28-53; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppPrefs.kt:79-82 --> | Delete the session, or wipe everything. |
| Documents you add (reports, photos) | Encrypted with AES-256-GCM streaming encryption (Tink) in the app's private `vault` folder; the key is wrapped by the Android Keystore. <!-- C18: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/vault/Vault.kt:15-18,27-36,47-70 --> A readable copy exists in the app's cache only while you view a document, and is removed when you press Close in the viewer, when you reset the app's data, and the next time the app starts (leaving the viewer with the back gesture does not remove it until then). <!-- C19: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/vault/Vault.kt:80-106,131-143; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/InjuryPhysioScreens.kt:696-700; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/MainActivity.kt:114 --> | Delete, then erase permanently (see below), or wipe everything. |
| Your AI provider API keys (if you enter any) | Encrypted with AES-256-GCM (Tink) under a key wrapped by the Android Keystore, in a private preferences file. <!-- C20: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/KeyVault.kt:28-40,45-60,78-83 --> | "Remove" on the key in Settings → AI coach, or wipe everything. <!-- C20b: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/KeyVault.kt:72-74; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:78-82,157 --> |
| Preferences | Your chosen coach model, the coach privacy switches, the AI providers you agreed to send facts to, the location of an imported model, and a counter of coach requests and tokens per model (never prompt or answer text), plus ordinary app settings. <!-- C21: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/AiSettings.kt:35-42,57-73,106-112; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppPrefs.kt:17-32 --> | Wipe everything. |
| An on-device AI model, if you import one | Copied from the file you pick into the app's private `on-device-models` folder. <!-- C22: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/OnDeviceLlmClient.kt:168-197; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:197-224 --> | "Remove" in Settings → AI coach, or wipe everything. <!-- C22b: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:229-237 --> |
| Planned practices and competitions, water, and exercise beside your sport | The same database. <!-- C78: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AthleteLog.kt:11-55 --> | Delete each one, or wipe everything. They are erased at once and can't be brought back. |
| Answers you save for entry and medical forms: your name, birth date, contact details, licence numbers, emergency contact, allergies, conditions, medicines, doctor and insurance. All are optional | The same database. <!-- C79: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AthleteLog.kt:57-65; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/FormsViewModel.kt:25-43 --> | Empty the answer and save, or wipe everything. |
| Raw video, only if you switched it on | See "The camera". | Delete from Review, retention setting, or wipe everything. |
| Your export signing key | A P-256 key pair made once in the Android Keystore; the private key never leaves the Keystore. The public key and its fingerprint are written into every export. <!-- C23: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/exchange/AndroidKeyProvider.kt:16-23,57-72; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:399-422 --> | Wipe everything deletes the key. <!-- C23b: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppDataReset.kt:27-32,82,92-95 --> |
| A temporary copy of the last file you shared, or of an export with documents while you add it | In the app's cache; the next share replaces the first, and the second goes when you add it or cancel. <!-- C24: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:228-231; app-android/src/main/res/xml/file_paths.xml:11 --> | Wipe everything clears the cache. <!-- C24b: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppDataReset.kt:68-73 --> |

**What "delete" means.** Deleting a session, scorecard, check-in, pain entry, injury, bow or document
hides it: it leaves your lists, your trends and your exports, but stays on your phone under
Settings → Data → Recently deleted until you restore it. Everything else you delete is erased at once: physio
plans and their sessions, medication, mood, life events, cycle entries, rest days, events, planned days, water,
exercise and form answers.
<!-- C25: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/SettingsViewModel.kt:75-96; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:548-562; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:1107-1117 -->
A deleted document can then be erased permanently, which removes its encrypted file, after a second
confirmation.
<!-- C26: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:568-590; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/DocumentRetraction.kt:14-36 -->
**Settings → Data → Wipe everything** (you must type WIPE) erases the database, the documents,
your API keys, imported models, raw video, caches, preferences and the Keystore keys.
<!-- C27: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/AppDataReset.kt:18,34-90; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:625-649 -->

[OWNER: state what happens to Crocodyl's data and to any raw-video clips when the app is
uninstalled, and the retention promise you want to make.]

### Home-screen widgets

If you place a Crocodyl widget on your home screen, it shows a short summary read from the same
local database: your last finished scorecard (round, score, arrows and the rig's name), this week's
arrows against your active plan's weekly target (and the plan's title on the largest size), or minutes
trained if archery is not one of your sports, the next
scheduled physio day with how many exercises and plans it holds, your readiness level with the
latest check-in's energy, sleep, number of sore regions and workload ratio, and your active rig with
its recorded tuning.
<!-- C70: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetSource.kt:63-82,117-231; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetRenderer.kt:327-329 -->
A widget never shows a physio plan's name, body regions or notes, the details of an injury, or any
mood, life-event, cycle, medication or document entry. The readiness widget shows the level, never
the reasons behind it; as in the app, pain, an injury or a life event can lower that level.
<!-- C71: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetModel.kt:427-438,506-512; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetSource.kt:176-214 -->
Android and your launcher (the app that draws your home screen) receive and draw what a widget
shows, on your phone, and anyone who can see your home screen can read it. Remove the widget to
stop.
<!-- C72: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetRefresh.kt:152; app-android/src/main/AndroidManifest.xml:86-193 -->
Widgets make no network request, and Crocodyl keeps no separate copy of your data for them. The only
file they write holds the app's version number, when the database could not be opened, so that
widgets stop retrying until you open the app.
<!-- C73: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/widget/WidgetSource.kt:263-290 -->

## What can leave your phone

### 1. The optional AI coach

Crocodyl has a built-in rule-based coach that works entirely on your phone with no key and no
network. <!-- C28: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:52-53,156-167 --> You can also ask an online AI model (from Anthropic, OpenAI, Google or DeepSeek), or an AI model that runs on your phone.

- **Off until you switch it on.** An online model needs your own API key for a provider you choose.
  With no key stored, asking stops before any call is made.
  <!-- C29: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/CloudLlmClients.kt:18-26; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:197-202; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/AnthropicClient.kt:40-41 -->
- **You see it first.** Before the first question to a provider, Crocodyl shows you the facts it
  would send, word for word, and sends nothing unless you agree. Later questions to that provider
  send your facts as they stand then, without asking again. You can take your agreement back in
  Settings → AI coach.
  <!-- C74: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:181-187,215-216; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CoachScreen.kt:216-238; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:172-174 -->
- **Only when you tap.** A request is sent only when you press "Ask". Nothing is sent on launch or
  on a schedule: that question and the key test below are the only callers of the app's network code.
  <!-- C30: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CoachScreen.kt:152-158; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:197-226; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:84,150 -->
- **Key test.** "Test the key" in Settings → AI coach asks the provider which models your key can
  use. It sends only your API key, and only when you press it.
  <!-- C31: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:84,150-156; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:59-81; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/HttpJson.kt:175-179 -->
- **What is sent.** The model id, fixed coaching instructions, a fixed question for the subject you
  chose, and a factsheet built from your own logs: training-load
  counts and how this week compares with recent weeks, sessions and minutes for each sport, streak, your bow set-up (name, type, draw
  weight, draw length), how your latest filmed archery session differed from your baseline (average angles and times, never the video) and hours since your last check-in, depending on what you have logged.
  <!-- C32: core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/CoachFacts.kt:52-63,88-142; core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/PromptBuilder.kt:24-28,46-52,58-72; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:365-408 -->
- **Your health goes only if you say so.** Your readiness with its reasons (which can reflect sleep,
  energy, soreness, pain and injuries), your active injuries, and medication taken in the last four
  weeks are sent only while "Share health facts" is on. It is off until you switch it on.
- **What is never sent to a cloud provider.** The text of your check-in and mood notes and life events, your cycle information, opponents' names, the names of climbs and session notes are
  never included. <!-- C33: core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/Redaction.kt:73-74; core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/CoachFacts.kt:69-75 --> A life event does not change the readiness that is sent either.
  <!-- C34: core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/Redaction.kt:70-72; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CoachScreen.kt:122-152 -->
  Camera frames, video, photos and documents are never included, and there is no free-typed chat:
  the prompt is the fixed instructions, the factsheet and the fixed question.
  <!-- C35: core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/PromptBuilder.kt:5-8,58-72 -->
- **You can see what was held back.** With each answer the coach screen lists the facts that were
  not sent and why.
  <!-- C36: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CoachScreen.kt:373-419; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/CoachViewModel.kt:193-195 -->
- **On-device model.** If you import a model file and select it, the coach runs on your phone and
  makes no network request.
  <!-- C37: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/OnDeviceLlmClient.kt:46,53-60; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:82-83 -->

- **Reporting a bad answer.** Every answer says that an AI wrote it and has a "Report this answer"
  button. It writes a mail with your reason, anything you add, the model's name, the app's version
  and the answer itself, and opens it in your own mail app. An answer can repeat facts about you, so
  read the mail first. Nothing goes until you send it.
  [OWNER: state how long you keep these mails.]
  <!-- C75: core-coach/src/main/kotlin/xyz/mdhv/formanalyser/coach/AnswerReport.kt:24-39; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CoachScreen.kt:289-305,308-350; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SupportMail.kt:12-28 -->
- **Links.** "Get a key from" opens the provider's own site in your browser, not in Crocodyl.
  <!-- C76: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/AiSettingsScreen.kt:143-145,287-296 -->

**Where an online request goes.** These are the only internet destinations in the app. Crocodyl's
maker runs no server and receives none of these requests.
<!-- C38: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/AnthropicClient.kt:335; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/OpenAiClient.kt:182; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/GoogleClient.kt:296; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/DeepSeekClient.kt:155; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:64-79 -->

| Provider | Question | Key test | How your key travels |
|---|---|---|---|
| Anthropic | `https://api.anthropic.com/v1/messages` | `https://api.anthropic.com/v1/models` | `x-api-key` header <!-- C39: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/AnthropicClient.kt:62; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:65 --> |
| OpenAI | `https://api.openai.com/v1/chat/completions` | `https://api.openai.com/v1/models` | `Authorization: Bearer` header <!-- C40: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/OpenAiClient.kt:47; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:70 --> |
| Google | `https://generativelanguage.googleapis.com/v1beta/models/` (`generateContent`, `streamGenerateContent`) | `https://generativelanguage.googleapis.com/v1beta/models` | `x-goog-api-key` header <!-- C41: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/GoogleClient.kt:62,159; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:75 --> |
| DeepSeek | `https://api.deepseek.com/v1/chat/completions` | `https://api.deepseek.com/v1/models` | `Authorization: Bearer` header <!-- C42: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/DeepSeekClient.kt:37; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/ModelDiscovery.kt:80 --> |

- Requests use HTTPS; the app does not allow plain-HTTP traffic.
  <!-- C43: app-android/src/main/AndroidManifest.xml:40; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/AnthropicClient.kt:335; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/OpenAiClient.kt:182; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/GoogleClient.kt:296; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/DeepSeekClient.kt:155 -->
- The provider also sees your internet address, as any website does.
- The provider's own terms and privacy policy govern what it does with a request.
  [OWNER: state your position on the AI providers as sub-processors, and whether any data
  processing agreement applies.]

### 2. Exports and sharing

- **You choose what goes into an export.** An export holds your training only, with exercise,
  planned days, rest days, pauses, events and the notes on them, unless you choose
  to add health data. Then you switch on each part yourself: check-ins with water, injuries with
  pain and physio, medication, documents, and your saved answers for forms. Private data (mood, life events, cycle, and raw-video records)
  can never be included.
  <!-- C44: core-exchange/src/main/kotlin/xyz/mdhv/formanalyser/exchange/ExportTier.kt:13-22; core-exchange/src/main/kotlin/xyz/mdhv/formanalyser/exchange/ConsentFilter.kt:66-72; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:96-125 -->
- **Forms.** In Settings → Forms you can copy your saved answers or send them with another app. They
  go only where you paste or send them. The coach never gets them.
  <!-- C80: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/FormsScreen.kt:100-154 -->
- Before you export, the screen lists what will leave the device and what stays.
  <!-- C45: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:127-152 -->
- Your sport sessions are part of an export, including your notes, the names of your climbs and any
  opponent's name you typed. Before you share one, check that the other person would not mind.
  <!-- C68: core-wellness/src/main/kotlin/xyz/mdhv/formanalyser/wellness/Privacy.kt:44; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:203-208 -->
- You can add a Crocodyl export back into the app, for example on a new phone. If it came from
  another profile, the app says so and adds it to yours only when you press "It's mine, add it".
  <!-- C77: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:262-286; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:290,313-316,669-753 -->
- Items you deleted, and the items that belonged to them, are left out.
  <!-- C46: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:1103-1118 -->
- **An export is a zip of readable JSON files plus a manifest. The manifest is signed with your
  device's key; nothing in the file is encrypted.** Anyone who gets the file can read it.
  <!-- C47: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:377-438 -->
- The manifest carries your public signing key and its fingerprint.
  <!-- C48: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:399-422 -->
- If you switch on Documents, the photos and PDFs themselves go into the export, readable by anyone
  who has the file, together with each one's title, type, size and checksum.
  <!-- C49: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/domain/ExportViewModel.kt:457-479; core-wellness/src/main/kotlin/xyz/mdhv/formanalyser/wellness/Privacy.kt:64 -->
- The file is written where you tell the system file picker, or handed to the app you choose in the
  share sheet.
  <!-- C50: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:73-78,176-196 -->
- You can also share your pairing fingerprint as text through the share sheet; nothing is shared
  unless you press the button.
  <!-- C51: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/ExportScreen.kt:163-171 -->

### Nothing else

The equipment studio shows pages bundled inside the app and is set up so that it cannot load
anything from the network.
<!-- C52: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/EquipmentAtelierActivity.kt:68-73,123-130,144-149,163-164 -->
The community directory screen is a static page with no records and no network access.
<!-- C53: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/CommunityDirectoryActivity.kt:13-33 -->

## Third-party components

Crocodyl uses Google's MediaPipe Tasks library for pose estimation. That library contains a
usage-statistics client which, left in place, would report the app's package name and version, the
task name and mode, and latency statistics to Google at
`https://firebaselogging.googleapis.com/v0cc/log/batch`.
<!-- C54: docs/crocodyl/DECISIONS-2026-10.md:64-82; app-android/build.gradle.kts:182-186 -->

Crocodyl does not allow that. The upload backend and the transport runtime that would send the
reports are excluded from every build.
<!-- C55: app-android/build.gradle.kts:187-190 -->
In their place the app ships a no-op sink that counts each event and discards it, without encoding,
storing or sending it.
<!-- C56: app-android/src/main/java/com/google/android/datatransport/runtime/TransportRuntime.java:12-23,45-51,70-74; app-android/src/main/java/com/google/android/datatransport/cct/CCTDestination.java:5-9 -->
A unit test checks both halves.
<!-- C57: app-android/src/test/kotlin/xyz/mdhv/formanalyser/app/MediaPipeTelemetrySinkTest.kt:28-50 -->
The release preflight fails if the built app's manifest contains the backend, its scheduler services
or `ACCESS_NETWORK_STATE`, and the app's own manifest strips that permission.
<!-- C58: tools/release/verify_manifest_contract.py:11-25,73-85; tools/release/verify_android_release.sh:55; app-android/src/main/AndroidManifest.xml:26 -->

The app declares no Firebase, Google Play services, advertising, billing or crash-reporting library,
and a test fails the build if one is added.
<!-- C59: app-android/build.gradle.kts:196-266; app-android/src/test/kotlin/xyz/mdhv/formanalyser/app/StoreClaimsTest.kt:175-194 -->
The libraries Crocodyl does ship, and their licences, are listed in Settings → About → Third-party
licences.

## Permissions, and why each exists

| Permission | Why |
|---|---|
| `CAMERA` | To see your form, to photograph a document for the vault and to photograph a target for End Scan. Camera frames are analysed on your device. The camera is optional: the app installs and works without one. <!-- C60: app-android/src/main/AndroidManifest.xml:6,11-14; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/CaptureScreen.kt:108-110; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/InjuryPhysioScreens.kt:274-289; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/EndScanScreen.kt:123-130 --> |
| `VIBRATE` | Haptic cues, for example to confirm a recorded arrow. You can turn them off in Settings → Appearance. <!-- C61: app-android/src/main/AndroidManifest.xml:7-10; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/theme/HyleHaptics.kt:61-66; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ui/SettingsScreens.kt:491-498 --> |
| `INTERNET` | Only for the optional online AI coach and the key test described above. <!-- C62: app-android/src/main/AndroidManifest.xml:18-20; app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/ai/providers/HttpJson.kt:75,127,187 --> |

These three are the complete list. The app does not ask for location, contacts, the microphone,
storage, notifications or network-state access.
<!-- C63: app-android/src/main/AndroidManifest.xml:5-26; tools/release/verify_manifest_contract.py:11-16 -->
The Android support library also declares one internal permission,
`com.asoc.crocodyl.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, that only this app can hold; it is not
something you are asked about.
<!-- C64: tools/release/verify_manifest_contract.py:15 -->

## Not a medical device

Crocodyl records and measures sports training. It is not a medical device. It does not diagnose,
treat, cure or prevent any medical condition, and it is not for clinical decisions. Ask a doctor or
another qualified professional before you act on anything in it that concerns your health.

## Children

Crocodyl is not directed at children. It never requires a date of birth or an age. You can save
your birth date for filling in forms, and it stays on your phone unless you copy, send or export it.
<!-- C65: app-android/src/main/kotlin/xyz/mdhv/formanalyser/app/data/Entities.kt:12-22 -->
[OWNER: age statement and minimum age.]

## Changes

If this policy changes, the "Last updated" date above changes with it, and the revised policy is
published at this same URL.

## Contact

Crocodyl is made by [OWNER: controller name and postal address]. Questions about this policy or the
app: [OWNER: contact e-mail]. [OWNER: governing law, if you want to state one.]
