# Launch audit, December 2026

**Date:** 2026-12-22. **Read at:** `main` @ `d13351c`. **Goal:** launch with archery, fencing (épée,
foil, sabre), bouldering/rock climbing and Muay Thai.

Method: findings come from the code and tests, not from the status documents. Nothing here was
checked on a physical phone. Where a finding is inferred, it says so.

**Since then:** four stacked draft pull requests act on this audit: archery angles (37), sessions for
every sport (38), camera reviews (39), and the store text, privacy policy and health wording (40). The
text below stays as it was found. What still needs a person is in
[`DEVICE_CHECKS.md`](DEVICE_CHECKS.md).

## 1. Verdict

Archery is a full product. The other three sports are not yet: fencing is a scoreboard that forgets
the bout when it closes, and Muay Thai and bouldering are each one form. None of the three reaches
the training load, streak, calendar, Home, Progress or coach. Onboarding and the store listing still
describe an archery app.

One archery defect matters more than any missing feature: with the phone upright, the form angles
measured against the horizontal or vertical were wrong (§3.1).

## 2. Branches

Everything from the October integration is on `main`, including `codex/production-hardening`,
`feat/immersive-visuals`, `claude/licence-hold`, `claude/export-retraction-leak` and
`release/v0.5.0-everything` (each is 0 commits ahead of `main`). What is not on `main`:

| Branch | What it holds | State |
|---|---|---|
| `claude/sharp-dirac-rhtv5w` (PR 29) | Six home-screen widgets | Draft, CI green on 4 Nov |
| `claude/multi-platform-porting-plan-nnvjug` (PR 28) | Desktop windows, keyboard shortcuts | Draft, CI green on 11 Nov |
| `feat/athlete-equipment-inventory` | Archery equipment catalogue (documents and JSON) | No PR, not used by the app |
| `claude/default-store-listings-u991hc` | New launcher icon and a 512 px Play icon | No PR, based on August's `main` |
| `codex/architecture-v2`, `codex/local-trust-foundation-2026-10-22` | Superseded; the decision record found no remaining difference | Nothing to take |
| Dependabot (9 PRs) | GitHub Action version bumps | Open |

## 3. What works, and what does not

`./gradlew test` and the Android workflow were last green on the open PRs. There are 423 `@Test`
functions in the tree: 17 in the archery module, 5 in fencing, 3 in Muay Thai, 3 in bouldering. The
Android workflow also runs a 20-case smoke suite on API 35, API 36 and a 16 KB-page emulator.

### 3.1 Archery

Works: rounds and scoring, target plotting, set matches, personal bests, photo-assisted end scan with
confirmation, camera capture with on-device pose, shot segmentation, personal baseline, replay, rigs
and tuning, export.

Defects found:

1. **Angles were read from a sideways, stretched image.** CameraX delivers the sensor's own buffer
   plus the rotation needed to make it upright ([CameraX image
   analysis](https://developer.android.com/media/camera/camerax/analyze)). MediaPipe uses that
   rotation to find the body but returns landmarks in the buffer it was given; its own rotated-hand
   test data shows this. The app then measured lean and tilt as if the image were upright, so in
   portrait an upright spine measured about 90° of lean. Separately, x and y are fractions of
   different lengths, so a true 45° segment read as 37° in portrait and 53° in landscape. Inferred
   from library source and test data, not from a phone. **Fixed in this change**, with tests. Form
   baselines recorded before the fix cannot be compared with later ones.
2. **Hidden joints were averaged in as if seen.** The model returns a guess for a joint it cannot
   see. In a 2026 BlazePose study, knee-angle error in a squat rose from 8.8° to 25.4° when
   low-confidence frames were kept ([PMC13730411](https://pmc.ncbi.nlm.nih.gov/articles/PMC13730411)).
   **Fixed here:** a feature is left out unless its joints were visible for half of the hold.
3. **Advice the data does not support.** Review turned "differs from your baseline" into instructions
   such as "bring the elbow into the arrow line", though a deviation has no better or worse
   direction; it called any downward slope fatigue; Progress described its repeatability figure as
   "1−CV", which the code does not compute. **Fixed here.**
4. A shot with no measurable feature would have scored 100 for stability. **Fixed here.**

Still unvalidated: every segmentation threshold, the end-scan constants and the DECISION-21 poundage
constants. They need range footage and Madhav's sign-off.

### 3.2 Fencing

Works: weapon picker, Prêt/Allez/Halte, a point for either side, undo.

Missing or wrong: nothing is saved, not even the finished bout. No clock, no bout formats, no épée
double touch, no cards or penalty touches, no priority minute, no record of which action scored, no
training or footwork session, no camera use. The app does not say which fencer is the user.

### 3.3 Muay Thai

Works: save a number of identical rounds with a focus, work and rest times, and effort.

Missing: a round timer, rounds that differ from one another, techniques worked, session segments,
camera use, delete.

### 3.4 Bouldering and climbing

Works: save one problem with grade, style, attempts and outcome. The form records one problem per
session, so a normal evening needs ten sessions.

Missing: several problems in a session, roped climbing altogether (top rope, lead, sport grades,
onsight/flash/redpoint), rest between attempts, session segments, camera use, delete.

### 3.5 Across the three newer sports

- Saved sessions reach the export file and nothing else.
- There is no way to delete an entry, though the database supports it.
- The screens ignore the theme chosen in Settings, and the journals draw themed cards on a fixed dark
  background.
- Four grade chips and three wall-style chips sit in rows that do not scroll or wrap, so they are cut
  off on narrow phones or at large text sizes.

### 3.6 Visible but not real

- **Local Multiplayer** on Home walks through six-digit pairing, then says pairing is not enabled.
- **Community directory** on Home lists categories with no entries and points users at a repository
  path.

Both should be hidden until they work.

## 4. What a phone can and cannot measure

| Question | Answer |
|---|---|
| Joint angles from one side-on camera | Usable as trends, not as measurements. BlazePose Heavy, lateral view, 2 m, 60 fps: RMSE 8.8° and ±12.6° limits of agreement for the knee in a squat, and the authors rule out precise longitudinal decisions ([PMC13730411](https://pmc.ncbi.nlm.nih.gov/articles/PMC13730411)). Crocodyl ships the Lite model, so expect no better. In front lunges, a different estimator was off by 15° to 29° at the knee depending on camera angle ([Sensors 2025, 25(3), 799](https://mdpi.com/1424-8220/25/3/799)). |
| Blade work | No. The model has no blade landmark, expert weapon speeds peak around 3 m/s in lunge studies ([Chen et al. 2017](https://pmc.ncbi.nlm.nih.gov/articles/PMC5302478)), and priority depends on contact and intent. Never adjudicated. |
| Strike counts, speed, power on a bag | No. Kicking feet reach 7 to 18 m/s and straight punches about 13 m/s ([Sports 2024, 12(3), 74](https://www.mdpi.com/2075-4663/12/3/74)). At 30 fps a 13 m/s fist moves 43 cm between frames, and the bag hides the contact. |
| Slow or held positions in shadowboxing | Partly: where the hands rest and how high a kick rises, side-on, one person in frame. |
| Climbing from behind | Partly. The hip path survives most occlusion; hands and feet do not. Hip-path entropy and stillness are established fluency measures, but both also rise with route difficulty, and stillness can be useful rest ([Orth et al. 2017](https://pmc.ncbi.nlm.nih.gov/articles/PMC5635808)). Comparable only between attempts on the same problem from the same tripod position. |
| Wrist sensor | Not in this launch. There is no watch app, and the motion-session brief requires a chosen placement and a validation protocol first. |
| Effort | Session effort × minutes is a reasonable load measure across all four sports; in boxers it tracked heart-rate load and can be asked ten minutes after training ([PMC3918568](https://pmc.ncbi.nlm.nih.gov/articles/PMC3918568/)). |

## 5. "Feature complete" for each sport

Common to all four: a session recorded as segments (warm-up, drills, core work, bouts, rounds or
climbs, cool-down); effort at the end; history with delete and undo; contribution to load, streak,
calendar, Home and Progress; export and import; no video kept unless the user asks.

| | Archery | Fencing | Muay Thai | Climbing |
|---|---|---|---|---|
| **Setup** | Side-on, full body, tripod | Side-on to the piste, one fencer, full lunge in frame | Side-on, one person, no partner in frame | Behind the wall, fixed tripod, whole problem in frame |
| **Recorded** | Ends, arrows, rounds | Bouts: format, clock, touches, cards, priority; what scored and where | Rounds: work, rest, focus, techniques | Problems and routes: grade system, wall, attempts, result, ascent style |
| **Measured by camera** | Form at anchor, draw and hold time | Lunge count, stance width relative to the body, front-knee angle, recovery time | Resting hand height, kick height | Time on the wall, share of time still, hip-path directness |
| **Never claimed** | Injury risk, group size from form | Right of way, touches, blade speed | Strike count, speed, power, damage | Grade, safety of a fall, hold quality |
| **Feedback** | Difference from own baseline | Which actions score and concede; lunge consistency | Work against plan; technique balance | Sends by grade; attempts to send; same-problem comparisons |

### Fencing: how the three weapons differ in the app

From the [FIE technical rules](https://static.fie.org/uploads/39/197428-technical%20rules%20ang.pdf):

| | Épée | Foil | Sabre |
|---|---|---|---|
| Target | Whole body (t.91) | Trunk only (t.77.1) | Above the hips (t.97.1) |
| Priority | None | Yes | Yes |
| Both score together | Yes, a double touch (t.92); not counted when it would decide the bout (t.38.1.b) | No | No |
| Direct elimination, first period | 3 minutes | 3 minutes | 3 minutes or eight touches (t.39.1) |

Shared: pools to 5 or 3 minutes (t.38); direct elimination to 15 or three 3-minute periods with one
minute of rest (t.39.1); a one-minute deciding touch after drawing lots for priority (t.38.2.b,
t.40.3). The non-combativity rule (t.124) appears in two different versions in the published text, so
the app leaves those cards to the referee.

### Muay Thai presets

Amateur rounds in one published rule set are 3 × 3 minutes for adult A class and 3 × 2 for B and C,
with one minute of rest ([Ontario](https://www.ontario.ca/document/amateur-combative-sport-rules-muay-thai-ring-sport-disciplines/part-iv-competition)).
Rules vary by body, so presets are named by their timing and not by an organisation.

## 6. Safety, medical claims and other people

- No screen says or implies diagnosis, injury prevention or clearance to train.
- **Acute:chronic load.** Readiness and the coach turn this ratio into "deload" and "rest" advice.
  It is a description of recent against usual training; the copy should say that and stop there.
- **Filming other people.** Bouts, pads and gyms put opponents, partners and children in frame. The
  new capture screens keep no video or frames, track one person, and ask the user to get everyone's
  agreement, and a parent's for a child, before filming. Archery video stays off by default, private
  to the app and excluded from exports.
- **Names.** Opponent names are optional and are never sent to the cloud coach.

## 7. Launch requirements

Checked against Google's pages on 2026-12-22.

| Requirement | State |
|---|---|
| Target API 36 for new apps since 31 Aug 2026 ([source](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)) | Met (`targetSdk = 36`) |
| Health apps declaration, required of every app ([source](https://support.google.com/googleplay/android-developer/answer/14738291?hl=en)) | The answer sheet lists four yes/no questions; the form now asks for categories. Activity and Fitness applies. Sleep, period tracking, medication and physical therapy have to be considered, because the app has those logs. |
| Description must say the app is "not a medical device and does not diagnose, treat, cure, or prevent any medical condition" and point to a professional ([source](https://support.google.com/googleplay/android-developer/answer/16679511?hl=en)) | **Missing from the listing** |
| In-app reporting of AI-generated content ([source](https://support.google.com/googleplay/android-developer/answer/13985936?hl=en)) | **Missing.** The coach can call a language model. Google's example is a chatbot central to the app, so whether this coach is in scope is a judgement. *Update: the online coach is out. What remains is a model file the user imports, answering fixed questions on the phone.* |
| Organisation account for "health apps, such as medical apps" ([source](https://support.google.com/googleplay/android-developer/answer/13634885?hl=en)) | Owner's decision; medication and physio logs make this worth settling before enrolling |
| New personal accounts: 12 testers for 14 days running ([source](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)) | Not started |
| Privacy policy on a public page and linked in the app | Drafted; owner facts are placeholders and the page has to go live |
| Data safety | Drafted; to be checked on the live form |
| Permissions | Camera and vibrate. *Update: internet removed with the online coach* |
| 16 KB pages, crash recovery, telemetry removed, third-party notices | In place and tested in CI |
| Listing, screenshots, icon | Archery only. No screenshots or feature graphic. A new icon waits on a branch |
| Signing | The release workflow already builds and signs. It needs the owner's key in the `production` environment and the signer decision approved. It fails closed until then. |

## 8. Build order

1. Archery measurement fix and honest copy (this change).
2. Sessions for the three newer sports: saved bouts, round timer, multi-climb sessions, segments,
   delete; all counted in load, streak, calendar, Home and Progress; sport choice in onboarding.
3. Camera review for footwork, shadowboxing and climbing, limited to §4.
4. Launch surfaces: hide what is not real, listing, declarations, privacy text, coach wording.
5. A phone build and the physical checks.

After launch: the watch app, the correlation graph, the body schema, and the shared personal-data
format. Each depends on a decision or a format that is still open, and none is needed for the four
sports to be useful.

## 9. Only the owner can decide

1. The application id (`com.asoc.crocodyl`) and whether a Play entry exists: permanent once a track
   opens.
2. The licence, and the signing key.
3. Personal or organisation Play account.
4. *Settled 2026-12-22: the online coach is left out.* Whether the language-model coach is in the first Play release. Without it, the internet
   permission, the data-sharing answers and the AI reporting question all disappear; the offline
   coach stays.
5. DECISION-21 poundage constants.
