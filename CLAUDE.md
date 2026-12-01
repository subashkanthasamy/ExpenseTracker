# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Expense Tracker is a **Kotlin Multiplatform (KMP)** app targeting Android, iOS and the web. The
Android app is built with Kotlin and Jetpack Compose (Material 3). The iOS app is SwiftUI with
its own Firebase integration. The web app is React + TypeScript consuming `shared/` compiled to
Kotlin/JS.

**Important:** Android is the reference implementation and is far ahead in *features*. All
three clients share the **same domain models and domain logic** from `shared/` — iOS through
`Shared.framework` (see `iosApp/iosApp/Models/SharedBridge.swift`), the web through Kotlin/JS
(see `web/src/shared.ts`). Each still supplies its own views and view models. See "Platform parity" below; treat any behaviour difference as
a real gap, not an assumption.

- **Package namespace:** `com.bose.expensetracker`
- **Min SDK (Android):** 24 | **Target/Compile SDK:** 36
- **Java compatibility:** 11
- **Build system:** Gradle with Kotlin DSL (`.kts`) and version catalog (`gradle/libs.versions.toml`)
- **KMP targets:** Android, iosX64, iosArm64, iosSimulatorArm64, js(IR)

## Project Structure

```
├── app/                    # Android app module (Jetpack Compose UI, Hilt DI, Firebase)
├── shared/                 # KMP shared module
│   ├── src/commonMain/     # Shared code (domain, data interfaces, UI state, utils)
│   ├── src/androidMain/    # Android platform code
│   ├── src/iosMain/        # iOS platform code
│   └── src/jsMain/         # Web platform code — the @JsExport bridge (web/WebBridge.kt)
├── iosApp/                 # iOS app (SwiftUI + Firebase)
│   ├── iosApp.xcodeproj    # Open this (no workspace — Firebase comes via SPM, not CocoaPods)
│   ├── Info.plist          # CFBundleURLTypes for the Google Sign-In callback
│   └── iosApp/             # Swift sources (auto-included via synchronized folder)
├── web/                    # Web app (React + TypeScript + Firebase JS SDK) — see web/README.md
│   ├── src/shared.ts       # Typed facade over the Kotlin/JS bridge
│   ├── src/data/           # Firestore access, incl. the two-query expense read
│   └── src/pages/          # Screens
├── kotlin-js-store/        # yarn.lock for the JS target — committed, keep it in step
└── gradle/libs.versions.toml
```

### Shared Module (`shared/`)
- **domain/model/** — All domain models (Expense, Category, Budget, etc.)
- **domain/repository/** — Repository interfaces (Auth, Expense, Category, etc.)
- **domain/usecase/** — Shared use cases (SMS parsing, export interface)
  (`smsimport/` is exported to Swift and usable there; only SMS *input* is Android-only)
- **data/local/** — Local data source interfaces + SyncStatus
- **data/remote/** — Remote data source interfaces
- **data/preferences/** — Preference interfaces (Theme, Biometric, SMS)
- **data/sync/** — Background sync scheduler interface
- **ui/state/** — All UiState data classes shared across platforms
- **ui/theme/** — Color constants as Long values
- **ui/navigation/** — Route definitions (@Serializable)
- **util/** — Currency formatting, VoiceExpenseParser, category emojis
- **di/** — Koin shared module

### App Module (`app/`)
- **data/** — Room DB, Firebase, DataStore, repository implementations
- **ui/** — Jetpack Compose screens, ViewModels (Hilt), navigation
- **di/** — Hilt DI modules

## Working agreements

- **Never commit without asking.** Finish the work, report what changed, and let the author
  decide when it lands. This includes `git commit`, `git push`, branch creation and PRs.
- **Don't write tests unless asked.** No unit tests, no instrumented tests, no test files added
  alongside a change on your own initiative. Verify with the build and compile commands below
  (and by running the app) instead. If a change genuinely seems to warrant a test, say so and
  let the author decide rather than writing one.

## Build & Test Commands

```bash
./gradlew :shared:allTests                        # The 69 shared tests, on Native AND Node
./gradlew assembleDebug                           # Build debug Android APK
./gradlew :shared:allMetadataJar                  # Compile shared commonMain
./gradlew :shared:compileKotlinIosArm64           # Compile shared for iOS
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64  # Build iOS framework
./gradlew :app:testFullDebugUnitTest              # Android unit tests (flavors: play, full)
./gradlew connectedAndroidTest                    # Run instrumented tests
./gradlew clean                                   # Clean build outputs

# Web
./gradlew :shared:jsBrowserProductionLibraryDistribution  # Build the npm package web/ consumes
./gradlew :shared:jsNodeTest                      # The 69 shared tests, on Node (runs on Linux)
./gradlew kotlinUpgradeYarnLock                   # After changing shared/ dependencies
cd web && npm install && npm run dev              # Dev server
cd web && npm run typecheck && npm run build      # Verify the web app
```


### Three traps when verifying a change

- **`./gradlew test` does not run the shared tests.** It resolves to `:app` only;
  `:shared:allTests` is the task. That runs them twice over — on Kotlin/Native
  (`iosSimulatorArm64`, `iosX64`), which needs macOS, and on Node (`jsNodeTest`), which does
  not. So the Native half is a no-op on Linux while the JS half still gives you all 69, which
  is why CI can check the shared logic on Ubuntu and keep the macOS job for the iOS build.
- **A green incremental build can hide a broken file.** Gradle skips compiling sources your
  change did not touch, so pre-existing errors elsewhere stay invisible until a clean build.
  Before claiming a build passes, use `--rerun-tasks` (or `clean`) if the change might have
  exposed something outside the files you edited. A CI failure that you cannot reproduce
  locally is usually this.
- **The JS target has two gotchas of its own.** Changing a `shared/` dependency changes
  `kotlin-js-store/yarn.lock`, and the build fails with "Lock file was changed" until you run
  `./gradlew kotlinUpgradeYarnLock` and commit it. Also note
  `rootProject.name` is `expense-tracker`, not `Expense Tracker`: the Kotlin/JS plugin uses it
  verbatim as an npm package name and yarn rejects a name containing a space.

## Architecture

- **KMP shared module** contains domain layer, data interfaces, UI state models
- **Android app** uses Hilt for DI, Firebase for backend, Room for local DB
- **iOS app** SwiftUI + Firebase (Auth + Firestore) directly, using **shared domain models**
  via `Shared.framework`. Swift-side views/ViewModels remain iOS-specific.
- **DI:** Koin (shared module), Hilt (Android app module). iOS constructs services by hand.

### Using shared models from Swift (`Models/SharedBridge.swift`)

Kotlin/Native's Obj-C export has three sharp edges the bridge smooths over. **Read the
bridge before touching model code.**

1. **Dates are `Int64` epoch millis, not `Date`.** Use the `…Value` accessors:
   `expense.dateValue`, `household.createdAtValue`, `goal.targetDateValue`. Passing `.date`
   to a `DateFormatter` is a compile error, which is the good outcome.
2. **Kotlin default parameter values are NOT exported.** The bridge adds `convenience init`s
   that restore them (and take `Date` instead of millis), e.g. `Expense(… date: Date …)`.
3. **Everything is read-only** — Kotlin data classes export with `let` properties and a
   full-argument `doCopy(...)`. The bridge provides `with(...)` / `addingHousehold(...)`
   helpers; prefer those over `doCopy`.

Other gotchas:
- `Shared.Category` **must be qualified** — bare `Category` is ambiguous in Swift.
- `AppUser` is `typealias AppUser = Shared.User`, avoiding a clash with `FirebaseAuth.User`.
- Kotlin enums export as NSObject singletons, so `budget.status == .exceeded` works but
  Swift `switch` pattern-matching does not.
- Shared models already provide computed properties — `Budget.percentage`/`.status`,
  `SavingsGoal.progress`/`.remaining`/`.monthlyNeeded`. Don't reimplement them in Swift.
- Encoding to Firestore is now a **pass-through**: the model already holds millis, so write
  `e.date` directly. Do not wrap it in a Date conversion.
- Types that legitimately stay Swift-only live in `Models/AppModels.swift`: `Reminder` (no
  shared counterpart), and `ChatMessage`/`InlineStat`/`CategoryBreakdown` (carry SwiftUI
  presentation state such as `Color`).

### Using shared code from TypeScript (`shared/src/jsMain/.../web/WebBridge.kt`)

Kotlin/JS has the same class of sharp edges as the Obj-C export, plus one that is worse.
**Read the bridge before touching model code.**

1. **`Long`, `commonMain` data classes and `List` are all non-exportable** — and the compiler
   reports each as a **warning**, then emits the module anyway with the type degraded to `any`
   in the `.d.ts`. Unlike the Swift side, where a wrong type is a compile error, here the build
   goes green while the TypeScript contract is silently broken. `shared/build.gradle.kts` sets
   `allWarningsAsErrors` on the JS target specifically to convert that back into a failure.
2. **`@JsExport` cannot be applied to anything in `commonMain`** — the annotation lives in
   `kotlin.js`. So the bridge is the only exported surface, and it takes and returns **plain JS
   objects** (`dynamic`), which is also exactly what the Firestore JS SDK hands back.
3. **Dates cross as `Double` epoch millis.** JS numbers hold integers exactly to 2^53, which is
   about ±285,000 years in millis, so nothing is lost.

`web/src/shared.ts` is the typed facade: it re-declares each bridge function with the real
TypeScript interfaces so no `any` escapes into the app.

Two conventions worth keeping:
- Colours are returned **both** as the ARGB number the Firestore document stores and as a CSS
  `#rrggbb`. Returning only the hex would make a web-seeded category unreadable to Android.
- The canonical icon key **is** the Material Symbols ligature name, so the web renders it
  directly with no mapping table — the step iOS needs for SF Symbols.

### iOS ↔ shared framework wiring

`iosApp.xcodeproj` builds the KMP framework itself via a pre-Sources run-script phase:

```
cd "$SRCROOT/.."
./gradlew :shared:embedAndSignAppleFrameworkForXcode
```

- `FRAMEWORK_SEARCH_PATHS = $(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)`
- `OTHER_LDFLAGS` includes `-framework Shared`
- `ENABLE_USER_SCRIPT_SANDBOXING = NO` — **required**, Gradle cannot run in the sandbox
- `embedAndSignAppleFrameworkForXcode` logs **SKIPPED** and that is correct: the framework is
  `isStatic = true`, so there is nothing to embed or sign. Don't "fix" it.
- Top-level Kotlin functions are exported per *file*, e.g. `getPlatformName()` in
  `Platform.ios.kt` is `Platform_iosKt.getPlatformName()` in Swift. Check
  `shared/build/xcode-frameworks/**/Shared.framework/Headers/Shared.h` for real Swift names.

## Firestore wire format

**Time fields are epoch milliseconds (`Long`/`Int64`) — never Firestore `Timestamp`.**

This bit us hard: iOS used to write `Timestamp`, which crashed Android with
`Field 'date' is not a java.lang.Number`, and in reverse silently decoded every
Android-written date as "now". Affected fields: `date`, `createdAt`, `updatedAt`, `targetDate`.

All three clients *read* either representation for backward compatibility —
`FirestoreDataSource.getEpochMillis()` on Android, `FirestoreService.decodeMillis()` on iOS,
`web/src/data/wire.ts` on the web — but all three must only ever *write* millis.
`tools/migrate-timestamps.js` normalises legacy documents.

The web reader was missing at first, and its failure mode is the one to remember:
`Number(someTimestamp)` is `NaN`, and every comparison against `NaN` is false. So a legacy row
did not error — it went **quietly absent**, still counted in a list's length but dropped from
every date range. That surfaced as an expense list of 59 beside a dashboard of 58.

## Error handling rules (learned the hard way)

- **Never catch `CancellationException`.** In Kotlin it extends `RuntimeException`, so a bare
  `catch (e: Exception)` swallows it and turns "coroutine cancelled" into a wrong answer.
  This made a cancelled household lookup look like "user has no household" and bounced
  signed-in users to household setup. `FirestoreDataSource` rethrows it explicitly.
- **Don't put a non-Compose-state guard in the `if` around a `LaunchedEffect`.** A
  recomposition re-evaluates the guard, the effect leaves the composition, and its in-flight
  work is cancelled. Keep once-only guards *inside* the effect.
- **A failed lookup is not an empty result.** Don't drive navigation off a `null` that could
  mean either.
- On iOS, Credential Manager reports provider-side refusals as *cancellations* — log
  `e.type`/`e.errorMessage` rather than assuming the user dismissed the sheet.

## Key Dependencies

### Shared (KMP)
- Koin (DI), kotlinx-serialization, kotlinx-datetime
- kotlinx-coroutines, multiplatform-settings
- **No Room, and no Ktor.** This section used to claim both. Room was never a `shared/`
  dependency (it lives in `app/`), and Ktor was declared but had zero references in the whole
  module — it has been removed, which also dropped 14 `ktor-*` modules from the web bundle.
  Every remaining dependency has a Kotlin/JS target, which is what made the web client possible
  without touching the domain layer.

### Android-only
- Jetpack Compose (Material 3), Navigation Compose
- Hilt, Room, Firebase (Auth + Firestore)
- CameraX, ML Kit, WorkManager, Biometric, DataStore, Coil


## Firestore security rules

`firestore.rules` is the source of truth — deploy with
`firebase deploy --only firestore:rules`. If that reports "Your credentials are no longer
valid" on a machine that exports `http_proxy`/`https_proxy`, the login is probably fine: the
Firebase CLI fails through some local proxies and reports it as an auth error. Check with
`env -u http_proxy -u https_proxy firebase projects:list`, and deploy the same way.
Two things to know before editing:

- **Households predating the change self-heal.** A member opening the household screen
  publishes the missing `inviteCodes/{code}` document — that is the only screen showing the
  code, so it heals exactly when the code is about to be shared. `tools/backfill-invite-codes.js`
  does it in bulk if you would rather not wait. Neither will repoint a code that already
  belongs to a different household.
- **Joining uses `inviteCodes/{code}`, not a query.** A `households` query on `inviteCode`
  would require every household to be readable by any signed-in user, which allows
  enumerating households, reading their codes and joining them. Create writes the household
  first and the lookup document second (the rules require the author to already be a
  member); join resolves the code then adds the user with `arrayUnion`, so no household read
  is needed. **Join must write `memberUids` and `roles.<uid>` in the same update** — the join
  branch rejects an update touching only one of them.
- **`households` read is `uid() in resource.data.memberUids`.** That deliberately also
  permits the "my households" query (`memberUids arrayContains uid`) — Firestore accepts it
  because the query is provably constrained to documents satisfying the rule. Changing this
  to a helper that does a `get()` would break that query.

### Roles and permissions

`firestore.rules` is the **only** enforcement. All three clients talk to Firestore directly
with the end user's credentials, so `Permissions` in `shared/domain/usecase/access/` exists to grey out
buttons, not to secure anything. Change the two together.

| | owner | admin | member | guest |
|---|---|---|---|---|
| read household | ✅ | ✅ | ✅ | ✅ |
| **delete household** | ✅ | ❌ | ❌ | ❌ |
| rename household, manage members, invite codes | ✅ | ✅ | ❌ | ❌ |
| shared config (categories, budgets, goals, recurring, assets) | ✅ | ✅ | ❌ | ❌ |
| own expenses | ✅ | ✅ | ✅ | ❌ |
| others' **shared** expenses | ✅ | ✅ | read | read |
| others' **personal** expenses | ✅ | ✅ | ❌ | ❌ |

- **`admin` is now a household role** (`roles.<uid> == "admin"`) — a co-manager the owner
  appoints. It is everything the owner can do except delete the household, which is deliberately
  not delegable since there is no ownership transfer.
- **The global `admin` custom claim is support access and maps to OWNER**, not to the household
  admin role. Mapping it to ADMIN would mean granting support access *removed* the ability to
  delete. Set it with `admin.auth().setCustomUserClaims(uid, { admin: true })`; it reaches the
  client on the next ID token refresh.
- **No role ever lives on `users/{uid}`.** That document is self-writable, so a role field there
  would be self-grantable and the whole model would collapse. Household roles live on the
  household document (which the holder cannot write); support access lives in a custom claim
  (which only the Admin SDK can set).
- **`ownerUid` is the creator and is immutable.** There is deliberately no ownership transfer:
  it would let a compromised session hand the household away permanently.
- **`memberUids` is an index, `roles` is the authority.** They must stay in step — the rules
  assert it — because the "my households" query reads the former.
- **Households predating this model** have neither field. Rules and clients fall back to
  `memberUids[0]` as owner and treat an absent role as `member`, so nobody is locked out.
  Run `tools/backfill-household-roles.js` **before** deploying the rules to pin it down; the
  fallback is positional and picks the wrong person if the creator has since left.
- **Only the owner can mint or rotate an invite code**, so holding a valid code *is* the
  owner's authorisation to join. A code shared onward by a member still works until rotated —
  closing that fully means moving the join into a Cloud Function that is the sole writer of
  `memberUids`/`roles`, then setting the join branch to `if false`.
- **Category seeding is owner-only** now. A member calling `seedPresetCategories` is denied;
  on iOS those writes are wrapped in `try?`, so it fails silently and they see an empty
  category list until the owner has opened the app once.

### Expense visibility (personal vs shared)

`Expense.scope` is `shared` or `personal`. Personal rows are visible only to their author and to
the owner/admins, and are excluded from every household figure.

- **`scope` is required on the wire.** The read rule tests `resource.data.scope` literally, so a
  row without the field is unreadable to members — it silently disappears rather than erroring.
  Run `tools/backfill-expense-scope.js` **before** publishing rules, and after shipping a client
  that writes the field. The literal test is deliberate: with `.get(key, default)` Firestore's
  query prover may refuse `where scope == 'shared'` as unprovable, and an unproven query is
  rejected outright.
- **Members read expenses with TWO queries, merged by document id** — `where scope == 'shared'`
  and `where addedBy == <uid>`. An unfiltered list is *rejected* for them, not filtered, so the
  whole list breaks rather than returning a subset. Owner/admin keep the single unfiltered
  listener. Merging by id matters: your own shared rows come back in both.
- **No `orderBy` on either query**, so they stay equality-only and need no composite index —
  which is why `firestore.indexes.json` is empty. The file has to exist all the same:
  `firebase.json` names it, and the CLI refuses even a rules-only deploy when it is missing.
  Both clients already sort locally.
- **The Android sync reconciles deletions** (`ExpenseDao.deleteSyncedNotIn`). The UI reads Room,
  and the sync used to only insert, so a row that became invisible — flipped to personal by its
  author — would keep rendering from the cache forever.
- **Totals are viewer-dependent by design.** The owner sees more than a member, so the same label
  can legitimately show different numbers. Everything household-level runs through
  `Permissions.sharedOnly`, and the figures say "shared" so the difference reads as a rule rather
  than a bug.
- **`getCategorySpending` filters `scope = 'shared' OR scope = ''`.** The blank is legacy rows,
  which `fromWire` maps to shared; filtering on `= 'shared'` alone would drop them from budgets.

### Account deletion (Android only so far)

`AccountDeletion` in `shared/domain/usecase/access/` decides what happens to each household;
`DeleteAccountUseCase` in `app/` carries it out. Three things are easy to get wrong:

- **An owner is blocked, not cascaded.** There is no ownership transfer, so an owner must
  delete each household they created first. Deleting it for them would destroy other members'
  data from a button labelled "delete *my* account".
- **Personal expenses go before the leave, shared ones stay.** Leaving removes the access
  needed to find the personal rows. Shared rows are household records and are kept — the
  privacy policy says so. Guests are skipped: the rules give them no expense delete at all.
- **The sign-in recency check comes first.** Firebase only refuses a stale sign-in at the final
  step, after the households are already left, so it is checked before anything is written.

`users/{uid}` is self-deletable for this; it was admin-only before. The household list comes
from a server-only `memberUids arrayContains` query, never from `householdIds` on the profile —
that list is self-written and can be stale, and a missed household keeps the uid in it.

Member ejection is available to the owner. Household deletion is owner-only and **cascades in
the client**, identically on all three: every subcollection (expenses, categories, budgets,
savingsGoals, recurring, assets, liabilities), then the invite code — only if it exists and
points at this household — then the household document. That order is forced: the rules for
everything underneath read the household document, so once it is deleted nothing else can be.
Any failure stops before the household goes, so a failed delete is safe to retry. A Cloud
Function remains the better home for deletion (it would not depend on one client finishing a
long run of writes) and for any stricter join policy.


## Design source

`docs/Expense Tracker/*.pdf` holds six screen designs: Home Dashboard, Timeline, Add
Transaction, Smart Insights, Analytics and AI Coach. The `-1` copies are re-exports of the
same frames (metadata-only differences) and are gitignored.

Tokens and shared components live in `iosApp/iosApp/Theme/DesignSystem.swift` (`DS.*`).
`AddEditExpenseView` is the first screen built against them.

**The designs are dark-only**, but `DS` surface and text tokens are **adaptive** — the dark
values come from the mockups, the light values are derived with the same hierarchy — so
screens follow the app's theme setting instead of forcing an appearance. Use `DS.*` for
surfaces and text rather than literal colours, or a screen will look wrong in one appearance.
Accents (`DS.accent`, `expense`, `income`, `ctaGradient`) are deliberately shared, except
`accentSoft`, which is darkened in light mode to stay readable on white.

## Platform parity (Android = reference)

Rough scale of the UI layers: ~13k lines of Compose vs ~2.6k of SwiftUI vs ~3.7k of React, so
both the iOS and web screens are thinner than their Android counterparts. Whole-client totals:
17.8k Kotlin in `app/`, 6.3k Swift, 5.6k TypeScript — over a shared core of 2.3k covered by 69
tests.

Domain models *and the domain logic* are shared — all three clients run the same `Permissions`,
`ExpenseFilter`, `CategoryPresets`, `CategoryIcons`, split calculators and currency formatting.
The gap is features and platform plumbing.

| Area | Android | iOS | Web |
|---|---|---|---|
| Dashboard, Expenses, Categories, Budgets, Savings, Net Worth, Household, Insights | ✅ | ✅ (thinner) | ✅ (thinner) |
| Financial Coach | 🚩 flag off | 🚩 flag off | ❌ not built |
| Email/password auth | ✅ | ✅ | ✅ |
| Google Sign-In | ✅ | ✅ | ✅ popup |
| Phone (OTP) auth | ✅ | ❌ | ❌ |
| Settings (theme, biometric, export, toggles) | ✅ | ✅ theme, biometric, export/import, reset | ✅ theme, CSV export |
| Notifications / reminders | ✅ | ✅ daily + bill (local notifications) | ❌ needs Web Push + a service worker |
| Recurring expenses | ✅ WorkManager (today-only) | ✅ launch catch-up (better) | ⚠️ manages rules, deliberately does not generate |
| Receipt scanner (OCR) | ✅ CameraX + ML Kit | ✅ Vision (shared heuristics) | ❌ not built |
| Voice expense entry | ✅ | ✅ SFSpeechRecognizer (shared parser) | ❌ not built |
| Export / import | ✅ | ✅ CSV + PDF export, CSV import | ✅ CSV export |
| Offline cache | ✅ Room | ❌ Firestore only | ✅ Firestore IndexedDB persistence (free) |
| Domain models **and logic** | ✅ `shared/` | ✅ `shared/` via Shared.framework | ✅ `shared/` via Kotlin/JS |
| Budgets / goals / recurring storage | ✅ Firestore | ✅ Firestore (same collections) | ✅ Firestore (same collections) |
| Sandbox / demo mode | ✅ | ❌ | ❌ |
| Leave household | ✅ | ❌ | ✅ |
| **Delete account** (required by Google Play) | ✅ | ❌ | ❌ |
| **SMS transaction import** | ✅ automatic | ⚠️ manual paste only — automatic is impossible | ⚠️ manual paste only — automatic is impossible |

### SMS import cannot be ported

iOS gives apps no API to read the SMS inbox. `ILMessageFilterExtension` only sees messages
from *unknown senders* and is explicitly designed so it cannot return content to the app.
Note the parsing logic itself (`SmsTransactionParser`, `SmsCategoryMatcher`) lives in
`shared/commonMain` and **is** callable from Swift today as
`SmsTransactionParser().parse(sender:body:receivedTimestamp:)` — only the input is
unavailable. Viable iOS substitutes: a Share Extension, a paste-to-parse field, or a bank
aggregator API (RBI Account Aggregator).


### Divergences to be aware of

- **Budgets, goals and recurring now share Firestore collections** across both platforms.
  Room remains only as the offline cache for expenses/categories, plus the one-time
  `LocalToFirestoreMigration` that lifts pre-existing local rows up.
- **Reminders are device-local on both platforms** by design — a notification schedule
  belongs to the device showing it.
- **Recurring generation is shared.** `RecurringScheduleCalculator` in `shared/` decides
  which days are due and both platforms call it — required for correctness now that they
  read and write the same `lastGeneratedDate`. Both catch up on missed days. **The web client deliberately
  does not generate**, only manages the rules: a third writer racing the two mobile clients
  against the same `lastGeneratedDate` would duplicate rows, and a browser tab is the least
  reliable of the three schedulers.
- **Budget alerts are dead code on Android** — `NotificationHelper.showBudgetAlertNotification`
  has no callers. Nothing to port until it is built or specified. On iOS a spending-threshold
  check cannot run in the background; it would fire on app open, or need Cloud Functions + FCM.


- **OCR text differs by engine.** ML Kit returns block text with rows intact; Vision returns
  one observation per text region, so `ReceiptScanService.reconstructLines` regroups them
  into visual rows. `ReceiptTextParser` assumes the label and amount share a line — keep that
  invariant if you touch either side.

### Android → iOS platform mappings

| Android | iOS equivalent |
|---|---|
| CameraX + ML Kit text recognition | VisionKit `DataScannerViewController` / Vision |
| SpeechRecognizer | Speech framework (`SFSpeechRecognizer`) |
| WorkManager / AlarmManager | `BGTaskScheduler` + `UNUserNotificationCenter` |
| DataStore | `UserDefaults` (or multiplatform-settings via shared) |
| Room | SwiftData, or move Room into `shared` for both |
| Hilt | manual construction / a small factory |

## Notes
- Firebase is on **both** platforms now (Auth + Firestore). iOS uses firebase-ios-sdk via SPM.
- Config files are **untracked**: `app/google-services.json`, `iosApp/iosApp/GoogleService-Info.plist`.
  A fresh clone cannot run either platform without obtaining both. CI materialises them from
  Actions secrets through `tools/ci-decode-secret.sh`, which accepts the secret **either**
  base64-encoded or as the verbatim file contents. That is deliberate: `base64 --decode` fails
  with a bare "invalid input" on a raw-pasted file or on base64 carrying CRLF/line wrapping,
  and because Actions masks the value the log cannot tell you which. `RELEASE_KEYSTORE` is the
  exception — binary, so it must be base64, and the script checks the JKS/PKCS#12 magic.
- Android debug builds must have the debug keystore SHA-1 registered in Firebase or Google
  Sign-In fails with a misleading "cancelled".
- Room stays in `app/` due to AGP 9.x KSP compatibility issues with KMP plugin.
- Compose Multiplatform not yet integrated (AGP 9.x compatibility). Shared module is pure Kotlin
  — which is exactly why it compiles to Kotlin/JS unchanged. The web client supplies its own
  React UI rather than sharing Compose.
- `System.currentTimeMillis()` replaced with `kotlinx.datetime.Clock` in shared code.
- `String.format()` not available in Kotlin/Native; use manual formatting in shared code.
