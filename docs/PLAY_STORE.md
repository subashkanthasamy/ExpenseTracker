# Publishing the Android app on Google Play

The path from this repo to a public Play Store listing. `<AppName>` stands for the brand name,
which is not chosen yet — replace it everywhere once it is.

The decisions this guide is built on:

| | |
|---|---|
| Listing | Public, free, no ads, no in-app purchases |
| Countries / language | India only, English only |
| Category / audience | Finance, 18 and over |
| Account | New **personal** Play Console account, on a dedicated Gmail address |
| Application ID | `com.bose.expensetracker` — permanent after the first upload |
| First version | `versionCode 1`, `versionName 1.0.0` |
| Upload | By hand, from the AAB the release workflow builds |
| Crash reporting | Play Console Android vitals only, no SDK |

---

## The timeline, and what sets it

A personal account created after November 2023 cannot publish to production directly. It must
first run a **closed test with at least 12 opted-in testers for 14 continuous days**, then apply
for production access. Nothing shortens that, so the realistic minimum is:

| Stage | Time |
|---|---|
| Code prerequisites (below) | your pace |
| Account registration and identity verification | 2–7 days |
| Internal test — smoke-test signing and sign-in | 1 day |
| Closed test | 14 days, after the first review passes |
| Production access application, then production review | up to ~2 weeks |

Start the account registration and tester recruitment **now**; both run in parallel with the
code work.

---

## Prerequisites in the code

None of these exist yet. Each is a separate change; update the status here as it lands.

| # | Change | Why Play needs it | Status |
|---|---|---|---|
| 1 | `play` and `full` product flavors. `play` has no `READ_SMS`/`RECEIVE_SMS` and no SMS toggle. Phone OTP sign-in was already switched off in every build (`showPhoneSignIn` in `LoginScreen.kt`) | SMS permissions are restricted and reviewed by hand; phone auth is the sign-in most likely to break only in the store build | ☑ done |
| 2 | "Leave household" and "Delete account" on Android, rules in `shared/` | Any app with account creation must offer in-app account deletion | ☑ built, rules deployed — not yet run against a real account |
| 3 | Privacy policy page and account-deletion page on the Netlify site, linked from Android Settings and the web sign-in page | Play requires a public URL for each, and the policy linked inside the app | ☑ drafted — **placeholders unfilled, not deployed** |
| 4 | Remove the hardcoded signing fallbacks from `app/build.gradle.kts` | The repo is on GitHub and the fallback password is in it | ☑ done — the old password is still in git history, so make a new key (section 2) |
| 5 | `app_name` → `<AppName>`, `versionName` → `1.0.0` | The installed app must match the listing | ◐ version done; name waits on the brand name |

### What "Delete account" does

Settings → Delete account. In order:

1. **Sign-in must be under five minutes old.** Otherwise it stops with "sign out, sign in
   again, then delete" before touching anything. Firebase enforces this itself, but only at the
   last step, by which time the households would already be left.
2. **Owner:** blocked. The message lists each household the account created and how many other
   members it has; the owner deletes those from the Household screen first. There is no
   ownership transfer by design, so the alternative would be deleting other people's data
   silently.
3. **Member or admin:** in every household they joined, their personal expenses are deleted and
   they are removed from `memberUids` and `roles` in one update. The shared expenses they added
   **stay** as household records.
4. **Guest:** removed from the household. The rules give guests no delete on expenses, so any
   personal rows from before a demotion stay, visible only to the owner and admins.
5. The `users/{uid}` document is deleted, then the Firebase Auth user.

Points 3 and 4 must appear in the privacy policy.

This needs one rules change — `users/{uid}` was deletable only by support, and is now
deletable by its own user. It was deployed to `expense-tracker-8005e` on 1 December 2026;
redeploy after any later change to `firestore.rules` with
`firebase deploy --only firestore:rules`.

iOS and web do not get in-app deletion in this round. That is a known parity gap; the App Store
has the same requirement if iOS is ever published.

### The privacy and deletion pages

Static files in `web/public/`, outside the React app, so they load without an account:

| Page | URL once deployed |
|---|---|
| Privacy policy | `https://expense-tracker-daily-shared.netlify.app/privacy.html` |
| Account deletion | `https://expense-tracker-daily-shared.netlify.app/delete-account.html` |

Before deploying, fill the placeholders — `[APP NAME]`, `[YOUR NAME]`, `[CONTACT EMAIL]`,
`[EFFECTIVE DATE]`. This must print nothing:

```bash
grep -n '\[[A-Z ]*\]' web/public/privacy.html web/public/delete-account.html
```

Then deploy the web app as in `web/NETLIFY.md` and open both URLs signed out. Read the policy
through as the person whose name is on it: it was written from the code, not by a lawyer, and
it commits you to answering requests within 30 days.

The Android Settings screen links to the policy URL above (`PRIVACY_POLICY_URL` in
`SettingsScreen.kt`). If the site ever moves, that constant moves with it.

### Worth checking while doing change 1

`RECORD_AUDIO` is declared, but voice entry launches the system recogniser through
`RecognizerIntent.ACTION_RECOGNIZE_SPEECH` (`NavGraph.kt:264`), which records in the
recogniser's own process. Nothing in `app/` requests the permission at runtime or uses
`AudioRecord`, `MediaRecorder` or `SpeechRecognizer`, so it is unused and can be dropped —
one less permission on the listing. Not yet removed.

---

## 1. Create the developer account

1. Create the dedicated Gmail address. It becomes the account owner, the public support email
   and the contact address in the privacy policy.
2. Register at <https://play.google.com/console/signup>, choose **Personal**, pay the one-time
   USD 25.
3. Complete identity verification (government ID) and device verification (install the Play
   Console app on a physical Android phone and sign in).

A personal account shows your **legal name and country** on the listing. A full address is shown
only for accounts that earn money on Play, which this one does not.

---

## 2. Create the upload key and enrol in Play App Signing

With Play App Signing, Google holds the key that signs what users install; you hold an *upload
key* that only proves the upload came from you. A lost upload key can be reset through support.
A lost app signing key, without Play App Signing, ends the app.

Generate a fresh key — do not reuse one made with the fallback password:

```bash
keytool -genkeypair -v \
  -keystore ~/keys/expense-tracker-upload.jks \
  -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Keep the keystore **outside the repo**, and store the file and both passwords in a password
manager. Then update the GitHub Actions secrets the release workflow reads:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE` | `base64 -i ~/keys/expense-tracker-upload.jks \| pbcopy` |
| `KEYSTORE_PASSWORD` | the store password |
| `KEY_ALIAS` | `upload` |
| `KEY_PASSWORD` | the key password |

Play App Signing is on by default for new apps; accept it when creating the first release.

---

## 3. Register the fingerprints in Firebase

**Skip this and Google Sign-In fails in the store build only**, with the misleading "cancelled"
error. The store build is signed by Google's key, not yours, so its fingerprint is one Firebase
has never seen.

After the first AAB is uploaded, open **Play Console → your app → App signing** (under
*Test and release → Setup*; older consoles call it *App integrity*) and copy:

- App signing key certificate: SHA-1 and SHA-256
- Upload key certificate: SHA-1 and SHA-256

Add all four in **Firebase Console → Project settings → Your apps → Android
(`com.bose.expensetracker`) → Add fingerprint**. Then download the new `google-services.json`,
replace your local copy and update the `GOOGLE_SERVICES_JSON` secret.

To read the upload key's fingerprints locally:

```bash
keytool -list -v -keystore ~/keys/expense-tracker-upload.jks -alias upload
```

### Confirm production data is ready

Before any tester installs the app, confirm against the live Firebase project:

1. `tools/backfill-household-roles.js` has been run — **before** the rules were deployed.
2. `tools/backfill-expense-scope.js` has been run. A row without `scope` is unreadable to
   members and disappears without an error.
3. `firestore.rules` in the repo is what is deployed: `firebase deploy --only firestore:rules`.
4. Email/password and Google are enabled under Authentication → Sign-in method.

---

## 4. Build the bundle

Play accepts only an Android App Bundle (`.aab`), not an APK.

Push a `v*` tag and `.github/workflows/release.yml` builds and attaches both. Locally, the four
signing variables must be set — there are no fallbacks, and a release build stops immediately
with "Release signing is not configured" without them:

```bash
export KEYSTORE_FILE=~/keys/expense-tracker-upload.jks   # absolute, or relative to app/
export KEYSTORE_PASSWORD=...  KEY_ALIAS=upload  KEY_PASSWORD=...
./gradlew :app:bundlePlayRelease --rerun-tasks
# → app/build/outputs/bundle/playRelease/app-play-release.aab
```

Debug builds need none of this.

Upload the `play` bundle only. The `full` APK attached to the same GitHub Release declares the
SMS permissions and would be rejected.

Every upload needs a higher `versionCode` than the last one, including uploads to test tracks
and uploads that were rejected. Bump it in `app/build.gradle.kts` before each one.

Install the release build on a real phone before uploading. R8 is enabled for release, and
minification problems (Firestore model classes, serialization) never show in a debug build.

---

## 5. Create the app and fill in "App content"

**Create app** → name `<AppName>`, default language English (India), type App, Free.

Then complete every item under **Policy → App content**. Review does not start until all are
done.

| Item | Answer |
|---|---|
| Privacy policy | `https://expense-tracker-daily-shared.netlify.app/privacy.html` |
| App access | "All or some functionality is restricted" → give the reviewer account (below) |
| Ads | No ads |
| Content rating | Questionnaire, category *Utility / Productivity*; no violence, no user-to-user chat |
| Target audience | 18 and over |
| Data safety | See the draft below |
| Financial features | Personal budgeting and expense tracking only; no loans, payments, investment or credit |
| Government apps, News, Health | No |

### Reviewer account

Create a real email/password account, put it in a household seeded with categories, a budget and
a few weeks of expenses, and enter the credentials under App access. Do not point reviewers at
sandbox mode: they follow login instructions literally, and a real account exercises the path
users take.

### Data safety — draft answers

These are a **draft from a first read of the code** and must be checked line by line when the
privacy policy is written. A wrong answer here is grounds for removal.

| Question | Draft answer | Basis |
|---|---|---|
| Collects or shares user data? | Collects: yes. Shares: no | Data goes to your own Firebase project only |
| Encrypted in transit? | Yes | Firebase SDKs use TLS |
| Can users request deletion? | Yes — `https://expense-tracker-daily-shared.netlify.app/delete-account.html` | Prerequisite 2 and 3 |
| Personal info: name, email, user ID | Collected, required, for account management and app functionality | Firebase Auth, `users/{uid}` |
| Financial info: other financial info | Collected, required, for app functionality | Expenses, budgets, goals, assets in Firestore |
| Photos | Not collected | Receipt OCR runs on-device (bundled ML Kit model); no Firebase Storage in the app |
| Audio | Not collected | Speech goes to the system recogniser, the app receives only text |
| SMS | Not collected | Not in the `play` build |
| App info and performance, device IDs | **Check** — possibly collected by ML Kit | Google's ML Kit data disclosure lists diagnostics its SDK sends on its own account; the privacy policy already mentions it |

Google publishes what each Firebase SDK collects on its own account (Auth records IP address and
user agent, for instance). Check that page and reflect it in both the form and the policy.

---

## 6. Store listing

| Asset | Requirement | Source |
|---|---|---|
| App name | 30 characters | `<AppName>: Household Expense Tracker` |
| Short description | 80 characters | to be drafted |
| Full description | 4000 characters | to be drafted |
| App icon | 512×512 PNG, 32-bit, under 1 MB | Export of the current launcher icon (white rupee on the purple-to-orange gradient) |
| Feature graphic | 1024×500 PNG or JPG | yours to supply |
| Phone screenshots | 2–8, each side 320–3840 px; use 1080×1920 or larger | Fresh captures from the `play` build |

`docs/screenshots/` are too small to use (10–40 KB each) and must be recaptured. Take them from
the `play` build so no screenshot shows SMS import or phone sign-in, which the listed app will
not have.

Do not mention SMS import in the description until the update that adds it is approved.

---

## 7. Internal test

**Test and release → Testing → Internal testing → Create release**, upload the AAB, add your own
Google account as a tester, and install through the opt-in link.

This track has no review and is live within minutes. It exists to catch the store-build-only
failures before the 14-day clock starts:

- [ ] Google Sign-In works (proves section 3 was done correctly)
- [ ] Email sign-up, sign-in and password reset work
- [ ] Creating a household, joining with an invite code
- [ ] Adding an expense, and seeing it on a second account
- [ ] Receipt scan and voice entry
- [ ] Delete account — as a member, and as an owner
- [ ] No SMS toggle and no phone sign-in anywhere in the UI

---

## 8. Closed test — the 14 days

1. Create a Google Group and add every tester's Google account to it. Recruit **15–20**: if the
   opted-in count drops below 12 at any point, the 14 days are no longer continuous.
2. **Testing → Closed testing → Create track**, add the Google Group as the tester list, set
   the country to India, upload the AAB and send it for review.
3. Once review passes, send testers the opt-in link. Each one must open it, accept, and install
   from Play.
4. Ask testers to actually use the app, and collect their feedback somewhere you can quote
   from. The production application asks what you tested, what feedback you received and what
   you changed because of it.

Shipping an update to the closed track during the 14 days is fine and does not reset the clock.

---

## 9. Apply for production, then release

After 14 days the dashboard offers **Apply for production**. Answer the questions about the
closed test concretely. Approval typically takes up to a week.

Then **Production → Create release**, promote the tested bundle, set countries to India, and
send for review. The first production review can take a week or more.

---

## After launch

### Bringing SMS import to the Play build

1. Move `READ_SMS` and `RECEIVE_SMS` into the `play` flavor.
2. Add a **prominent disclosure** screen shown before the permission prompt: what is read (bank
   transaction alerts), why, and that parsed transactions are stored in your account.
3. Submit the **Permissions Declaration Form** (App content → Sensitive permissions), selecting
   the *SMS-based money management* exception, with a short video showing the feature.
4. Update the Data safety form and privacy policy to include SMS.

If the declaration is refused, the update is rejected and the live app is untouched — which is
why this is an update and not part of the first submission.

### Other follow-ups

- Publishing from CI (a Google Cloud service account and `gradle-play-publisher` or
  `r0adkll/upload-google-play`) once manual uploads become a chore.
- Phone OTP in the `play` build: needs the Blaze plan and Play Integrity configured against the
  app signing key.
- Account deletion on iOS and web.

---

## Troubleshooting

| Symptom | Cause |
|---|---|
| Google Sign-In "cancelled" in the Play build, fine in debug | App signing key SHA-1 not in Firebase — section 3 |
| "Version code 1 has already been used" | Bump `versionCode`; every upload consumes one, even rejected ones |
| "Your app bundle is signed with the wrong key" | Built with a different keystore than the first upload; check the four signing secrets |
| Crash on launch in release only | R8 stripped something; reproduce with a local `play` release build and add a keep rule |
| Upload rejected for `READ_SMS` | The `full` flavor was uploaded instead of `play` |
| "Apply for production" stays greyed out | Fewer than 12 testers opted in, or not for 14 continuous days |
| Members see an empty expense list after launch | `scope` backfill not run — section 3 |
| `firebase deploy` or `firebase login --reauth` says "credentials are no longer valid" or "Failed to make request" | The shell exports `http_proxy`/`https_proxy` and the Firebase CLI fails through that proxy; the login is fine. Prefix the command with `env -u http_proxy -u https_proxy` |
| `firebase deploy` says `firestore.indexes.json does not exist` | The file must exist even for a rules-only deploy; it is committed empty because no composite index is needed |
