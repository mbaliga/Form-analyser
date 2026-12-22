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
| Activity and Fitness | **Yes** | Sessions, load, scoring, camera reviews. |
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
**Nothing is collected and nothing is shared.** The app has no internet access: the merged manifest
holds no `INTERNET` permission, a test fails if network code or the permission comes back, and the
release check rejects it.

| Question | Answer |
|---|---|
| Does the app collect user data, meaning send it to the developer? | **No.** The developer runs no server. Everything is processed and stored on the device. |
| Does the app share user data with third parties? | **No.** It cannot reach a network. A file the user saves or shares themselves is a user-initiated transfer, which the form does not count as sharing. [OWNER: confirm against the live form.] |
| Encrypted in transit? | Not applicable: nothing is transmitted. |
| Deletion? | **Yes, in the app.** Per-item delete (kept under Settings → Data → Recently deleted until restored; documents can then be erased permanently) and Settings → Data → Wipe everything. |

Exports are files the user saves or shares themselves; the app sends them nowhere. They are signed,
**not encrypted**.

The point a reviewer will look for, and the answer:
- **Camera frames are processed on device by MediaPipe BlazePose and are never
  transmitted.** Raw session video is off by default; when the user switches it on it is kept in
  the app's own storage, is never exported and never sent.
- Filming in fencing, Muay Thai and climbing never writes a picture or a video. Only the numbers are
  kept, with the session.
- Sessions, shots, scores and the baseline live in a local Room database.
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

These two are the complete list. MediaPipe's own manifest asks for `INTERNET` and
`ACCESS_NETWORK_STATE`; both are stripped from the merged manifest. If a future feature adds a permission, revisit this whole
section and the Data safety answers above.

### Content rating
- Category `Utility, Productivity, Communication, or Other`.
- **"Does the app use the camera to capture images of the user?"** If the
  questionnaire raises it: yes, on device, never transmitted or shared.
- **Generated text.** The coach is a set of written rules. A user can also import a language model
  file of their own, which then answers five fixed questions on the phone. There is no chat and no
  free typing, and Crocodyl ships no such model. Google's AI-generated content policy names chatbots
  and image or video generators as its examples and does not mention this case (checked 22 December
  2026). [OWNER: answer any generative-AI question on the current questionnaire with that.]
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
- [ ] Icon 512x512 and feature graphic 1024x500.
- [ ] Screenshots, one or two for each sport: archery capture and scoring, a fencing bout, the round
      timer, a climb log, a camera review. Use real sessions, because made-up numbers show.
- [ ] Nobody identifiable other than you appears in a screenshot.
