# Crocodyl — Play Console answer sheet

> Only the **deltas** from `Personal-Tracker/store/HOUSE_DEFAULTS.md`.

> Nothing here has been submitted. Facts only the owner knows are `[OWNER: …]` placeholders; the
> owner-only items are listed in §5 of `docs/crocodyl/DECISIONS-2026-10.md`. The statements below
> match `docs/store/privacy-policy.md`, where every behavioural sentence cites its source line.

| | |
|---|---|
| applicationId | `com.asoc.crocodyl` |
| Version | read from `app-android/version.properties` |
| Category | **Health & Fitness** |
| Tags | archery, fencing, Muay Thai, climbing, training log |
| Contact email | [OWNER: contact e-mail] |
| Website | `https://asystemofcells.com/crocodyl` [OWNER: confirm] |
| Privacy policy | `https://asystemofcells.com/crocodyl/privacy` [OWNER: confirm the hosted page serves exactly the text of `docs/store/privacy-policy.md`] |

> **The application id is permanent once a Play track is open.** The build produces
> `com.asoc.crocodyl` and decision 6 of the decision record keeps it as the single id for every
> channel. Whether it is final, and whether a Play Console entry already exists under it, is
> Owner-only item 3. [OWNER: confirm `com.asoc.crocodyl` before the first upload.]

## Deltas from the house defaults

### Health apps declaration: required for every app
Play now asks which health features the app has instead of the older yes or no questions
(checked 22 December 2026 on support.google.com/googleplay/android-developer/answer/14738291).
The form itself decides the wording, so re-read it when filling it in.

| Feature on the form | Tick? | What in the app it covers |
|---|---|---|
| Activity and Fitness | **Yes** | Sessions, load, scoring, camera reviews, exercise log. |
| Nutrition and Weight Management | [OWNER: likely yes] | The water log, and a weight class saved for forms. |
| Sleep Management | [OWNER: likely yes] | The check-in stores a sleep rating. |
| Period Tracking | [OWNER: likely yes] | The optional cycle log. |
| Medication and Treatment Management | [OWNER: likely yes] | The optional medication list and physio plans. |
| Physical Therapy | [OWNER: likely yes] | Physio plans and exercises. |
| Medical device, clinical decision support, human subjects research | **No** | The app makes no medical claim and changes no treatment. |

Leaving a feature out is the riskier mistake: a reviewer can open every one of these screens. If you
would rather declare only Activity and Fitness, the cycle, medication and physio screens have to
leave the Play build first.

The listing has to say that the app is not a medical device and does not diagnose, treat, cure or
prevent any condition, and to send people to a professional. It does, and so does Settings > About.
Keep every other line free of injury, rehabilitation or health claims.

### Data safety
**Nothing is collected by the developer. One optional, user-initiated transfer to a third party
the user chooses: a question to an online AI model.**

| Question | Answer |
|---|---|
| Does the app collect user data, meaning send it to the developer? | **No.** The developer runs no server. Everything is processed and stored on the device. A report about an AI answer is a mail the user sends from their own mail app. [OWNER: confirm against the live form that such a mail is not collection by the app.] |
| Does the app share user data with third parties? | **Yes, optionally and only when the user asks.** If the user enters their own API key for an AI provider and asks the coach a question, a redacted factsheet goes to that provider. The first time, the app shows the exact facts and asks for agreement; it can be taken back in Settings. Play counts a transfer to a third party as sharing. [OWNER: confirm this classification against the live Data safety form.] |
| Data types shared | **Health & fitness info** (training load, sessions and minutes for each sport; readiness, injury regions and severity, and recent medication only while the user has switched on "Share health facts" on the coach screen) and **App activity** (session and shot counts, streak). [OWNER: map these to the exact data types on the live form.] |
| Recipients | Only the provider the user chose: `https://api.anthropic.com`, `https://api.openai.com`, `https://generativelanguage.googleapis.com` or `https://api.deepseek.com`. |
| Is the sharing optional? | **Yes.** The app, including its offline rule coach and the on-device model option, works fully without it. |
| Encrypted in transit? | **Yes.** HTTPS only; cleartext traffic is disabled. |
| Deletion? | **Yes, in the app.** Per-item delete (sessions, scorecards, check-ins, pain, injuries, bows and documents are kept under Settings → Data → Recently deleted until restored, and documents can then be erased permanently; plans, water, exercise and form answers are erased at once) and Settings → Data → Wipe everything. |

Never shared, whatever the settings: the text of check-in and mood notes and life events, and cycle information; opponents' names and session notes; camera frames,
raw video, photos, documents and the answers saved for forms. Exports are files the user saves or shares themselves; the app
sends them nowhere. They are signed, **not encrypted**.

The point a reviewer will look for, and the answer:
- **Camera frames are processed on device by MediaPipe BlazePose and are never
  transmitted.** Raw session video is off by default; when the user switches it on it is kept in
  the app's own storage, is never exported and never sent.
- The same switch covers fencing, Muay Thai and climbing. While it is off, filming them writes no picture
  and no video, and only the numbers are kept, with the session.
- Answers saved for entry and medical forms (name, birth date, contact details, licence numbers, medical
  notes) stay in the local database. The user copies or sends them; the app sends them nowhere, and the
  AI coach never gets them.
- Sessions, shots, scores and the baseline live in a local Room database.
- **Home-screen widgets** (only if the user places them) show a short summary from that database on
  the device's home screen, drawn by the launcher on the device; nothing is sent anywhere, and no
  physio plan name, injury detail, mood, life-event, cycle, medication or document entry is shown.
  See "Home-screen widgets" in the privacy policy. [OWNER: review with that section.]
- The pose model (`pose_landmarker_lite.task`) is **bundled inside the app**, so the installed app
  makes no model download and the form analysis works fully offline.
- **Google's MediaPipe Tasks library contains a usage-statistics client** that would report the
  package name, version, task name and mode, and latency statistics to
  `https://firebaselogging.googleapis.com/v0cc/log/batch`. Crocodyl excludes the upload backend,
  replaces the transport runtime with a no-op sink and strips `ACCESS_NETWORK_STATE`; the release
  preflight fails if the backend, its services or that permission reappear in the merged manifest.
  No analytics or advertising library is declared.

### Permissions
| Permission | Why | Play form? |
|---|---|---|
| `CAMERA` | Form capture, movement reviews, and document and target photos. | No form, but the in-app rationale must be shown before the first request. |
| `VIBRATE` | Haptic cues, which the user can turn off. | No. |
| `INTERNET` | Only the optional online AI coach and the key test. | No. |

These three are the complete list; `ACCESS_NETWORK_STATE`, which a library used to contribute, is
stripped from the merged manifest. If a future feature adds a permission, revisit this whole
section and the Data safety answers above.

### AI-generated content
Play's policy covers apps that make content with AI, and asks for a way to report offensive answers
from inside the app (checked 22 December 2026 on
support.google.com/googleplay/android-developer/answer/13985936).

| What the policy asks | What Crocodyl does |
|---|---|
| Say that it is AI | Every answer ends with "Written by" and the model's name, "an AI model. It can be wrong." |
| Report from inside the app | "Report this answer" under every answer. The user picks unsafe, offensive, wrong or something else, and can add a note. The answer is hidden and a finished report opens in the mail app. |
| Keep harmful content out | No open chat: five fixed subjects over the user's own numbers, instructions that forbid diagnosis and treatment advice, and the provider's own safety systems. A refusal by the model is shown as one. |

The report leaves by mail because there is no server to receive it. The policy says "without needing
to exit the app", and a reviewer could read the mail app as leaving. If Play objects, the choice is a
web form or a mail service that receives reports, which means running something.
[OWNER: accept this, or ask for the other.]
The address comes from `app-android/support.properties`; the release workflow stops while it is blank.

### Content rating
- Category `Utility, Productivity, Communication, or Other`.
- **"Does the app use the camera to capture images of the user?"** If the
  questionnaire raises it: yes, on device, never transmitted or shared.
- The optional AI coach shows text written by a model the user chooses. See the next section.
  [OWNER: answer any generative-AI question on the current questionnaire.]
- Everything else No. Expected **Everyone**.

### Monetisation
- **No in-app purchases in this app today.** Keep the IAP answer and the digital-purchases
  question as "no".
- The paid **Baseline** add-on (the EEG biosignal channel, from the separate
  `baseline` repo) is a **different product**. If it is ever sold *through* this
  app, this section, the IAP answer and the content rating's digital-purchases
  question all change.

## F-Droid
See `docs/crocodyl/DECISIONS-2026-10.md`, decision 4 (channels and their order) and decision 12
(anti-features), and `fdroid/README.md` for the recipe. Nothing is submitted until the owner
answers items 1 to 4 of §5 there.

## Pre-submit checklist

- [ ] Owner-only items 1 to 4 of §5 in `docs/crocodyl/DECISIONS-2026-10.md` answered (licence,
      copyright facts, application id, signing key).
- [ ] Privacy policy hosted at the URL above, identical to `docs/store/privacy-policy.md`, with
      every `[OWNER: …]` placeholder filled in.
- [ ] Data safety form answered as above and checked against the live form.
- [ ] Listing text reads "Free to install and use. Source code is published; see the repository
      licence." until a licence is granted (`LICENSING.md`).
- [ ] Closed test with the number of testers and days Play currently requires for a personal
      account (decision 4 records 12 testers for 14 days).
- [ ] Build from `main` at the release tag, signed with the owner's key.
- [x] Icon 512x512: `fastlane/metadata/android/en-US/images/icon.png`.
- [ ] Feature graphic 1024x500.
- [ ] `supportEmail` set in `app-android/support.properties`, the same address as on the listing.
- [ ] Screenshots, one or two for each sport: archery capture and scoring, a fencing bout, the round
      timer, a climb log, a camera review. Use real sessions, because made-up numbers show.
- [ ] Nobody identifiable other than you appears in a screenshot.
