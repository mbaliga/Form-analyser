# Steps only the owner can do, in order

Everything before these is built and checked on every pull request (`release-candidate`). The release
workflow stops at its first step until 1 to 3 are done. Background: `PRODUCTION_RELEASE_RUNBOOK.md`.

## 1. The signing key

Do this once. Works in Termux (`pkg install openjdk-17 gh`) and in any terminal with Java and the
GitHub CLI signed in as you. Nobody else, and no assistant, should see the file or the password.

```sh
mkdir -p ~/crocodyl-key && cd ~/crocodyl-key

# Asks for one password, twice. There is no way to get it back.
keytool -genkeypair -keystore crocodyl-release.p12 -storetype PKCS12 \
  -alias crocodyl -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Crocodyl"

# The fingerprint: 32 pairs after "SHA256:". It is public.
keytool -list -v -keystore crocodyl-release.p12 -alias crocodyl | grep "SHA256:"
```

Copy `crocodyl-release.p12` to two places that aren't this device, and the password to your password
manager. Losing either means the app can never be updated outside Play.

On GitHub, open the repository's Settings > Environments, create `production`, and make yourself a
required reviewer. Then add the five secrets. Each command below asks for the value or reads the file:

```sh
R=mbaliga/Form-analyser
base64 crocodyl-release.p12 | tr -d '\n' | gh secret set CROCODYL_RELEASE_KEYSTORE_BASE64 --env production --repo $R
gh secret set CROCODYL_RELEASE_KEY_ALIAS --env production --repo $R --body crocodyl
gh secret set CROCODYL_RELEASE_STORE_PASSWORD --env production --repo $R
gh secret set CROCODYL_RELEASE_KEY_PASSWORD --env production --repo $R     # the same password
gh secret set CROCODYL_RELEASE_CERT_SHA256 --env production --repo $R      # the fingerprint
```

## 2. The app id

`com.asoc.crocodyl` is permanent once the first upload is made. Confirm it, and check that your Play
Console has no app under it already. It is a different app to Android from the old GitHub builds
(`xyz.mdhv.formanalyser`), so nobody's install breaks, and nobody's old data moves without an export.

With 1 and 2 settled, `tools/release/signer_continuity_decision.json` can be set to `approved`, with
your decision as the reference and the fingerprint as the evidence.

## 3. The support address

Set `supportEmail` in `app-android/support.properties`. It is public: it is where reports of bad AI
answers go, and Play shows one on the listing.

## 4. The licence

Until it is granted, the code is all rights reserved, and F-Droid is not possible. Play does not need
it. The choice and the consents it needs are items 1 and 2 of §5 in `DECISIONS-2026-10.md`.

## 5. The Play account

A new personal account needs 12 testers for 14 days running before anything can go public. Google asks
for an organisation account for medical apps; Crocodyl isn't one, but it holds a medication list and
physio plans, so read the page the audit links before you enrol.

## 6. Store page and forms

- Fill in every `[OWNER: ...]` in `docs/store/privacy-policy.md` and put the page live at
  `https://asystemofcells.com/crocodyl/privacy`.
- Go through the Health apps, Data safety and content rating forms with `docs/store/play-console.md`.
- Screenshots from real sessions, and a 1024x500 feature graphic.

## 7. A phone and a key

Work through `DEVICE_CHECKS.md`. No real company has answered the online coach yet, because that
needs your own key.

## 8. Release

Merge to `main`, then create the branch `release/v0.7.0` from it. The workflow builds, asks you to
approve, signs, tests the signed app and publishes the APK, the bundle and their checksums. On Play,
choose "Export and upload a key" so that Play signs with the same one, then upload the bundle.
