# Ledger for Android (Galaxy S21 FE, fully on-device)

A native Android version of the web Ledger in `../Frontend` + `../Backend`,
with one big change: **all data lives on the phone** — no server, no
PostgreSQL, no sign-in, no internet permission.

## What this repository is

Ledger is a personal/business bookkeeping app: accounts (Cash, Shop,
Savings…) with opening balances, plus credit (money in) and debit (money
out) entries showing a running balance after each entry. The repo has
three parts:

| Folder | What it is | Where data lives |
| --- | --- | --- |
| [`Backend/`](../Backend/README.md) | FastAPI + PostgreSQL web API | PostgreSQL on the PC running the server |
| [`Frontend/`](../Frontend/README.md) | Dependency-free web UI for that API | Server-side, via the API |
| `Android/` (this folder) | Native Kotlin/Compose app | **On the phone only** (SQLite/Room) |

## Install the web version instead (PC or phone browser)

If you'd rather run the web version: install Python 3.12+, PostgreSQL and
`uv` on a PC, create the `LedgerDataBase` database, copy
`Backend/.env.example` to `Backend/.env`, run
`uv sync --group dev` + `uv run alembic upgrade head` +
`uv run uvicorn run_server:app --reload` in `Backend/`, then serve
`Frontend/` with `py -m http.server 5173 --directory Frontend` from the
repo root and open <http://127.0.0.1:5173>. Full step-by-step
instructions — including opening the web UI from your Android phone's
browser over home Wi-Fi (`--host 0.0.0.0`, `CORS_ORIGINS`, LAN IP) — are
in [`Backend/README.md`](../Backend/README.md) and
[`Frontend/README.md`](../Frontend/README.md). This Android app is the
alternative that needs none of that: build/install the APK below and it
runs entirely on the phone.

## Where the data is stored

Room (SQLite) keeps the database at:

```
/data/data/com.ledger.app/databases/ledger.db
```

That's Android's app-private storage: only this app can read it, it
survives reboots and app updates, and it needs no permissions. It is
deleted only if you uninstall the app or clear its storage — so the app
also has **Backup all data (JSON)** and **Restore backup…** in the
overview ⋮ menu, plus per-account **Export CSV** in the account ⋮ menu.

## What was kept, ported, and dropped from the web app

| Web app (`Backend/` + `Frontend/`) | This Android app |
| --- | --- |
| `accounts` (name, initial_balance, created_at) | Same table in Room, money as integer paise |
| `ledger_entries` (date, payer_payee, credit XOR debit) | Same table in Room, epoch-ms timestamps |
| Running balance via SQL window function (`accountAPI.list_entries`) | Same over-all-entries-then-filter rule, computed in `LedgerViewModel` (Room's SQL verifier rejects the backend's subquery/window form) |
| Current balance = opening + Σ(credit − debit) | Same, computed in SQL |
| Date-range filter on entries | Same, but **local-timezone days** (see below) |
| Overview: total balance, account cards | Same, adapted to a phone list + FAB |
| Create/edit/delete accounts and entries, cascade delete | Same |
| FastAPI server + PostgreSQL + Alembic | **Dropped** — Room/SQLite on-device |
| Register/login, bcrypt, JWT (30-min expiry) | **Dropped** — one user (the phone owner), app sandbox is the boundary |
| API address setting, CORS, bearer token in localStorage | **Dropped** — nothing to connect to |
| Cursor pagination (50/page) | **Dropped** — a personal ledger's entries load locally in one Flow; `LazyColumn` only renders what's on screen |
| Amounts as decimal strings, converted with `Number()` in JS | **Fixed** — integer paise end to end, formatted only for display |

Two behaviours were deliberately changed:

1. **Date filtering uses local days.** The backend interpreted
   `from_date`/`to_date` as UTC day boundaries, so an entry made late at
   night in India could fall on the previous day in a filtered view.
   Here the bounds are start-of-day in the phone's timezone.
2. **Entries show newest first.** The web table was chronological, which
   is awkward on a phone. The running `Bal.` figure is still the balance
   after that entry in chronological order.

## Tech stack

- Kotlin 2.0.21 + Jetpack Compose (Material 3), single activity
- Room 2.6.1 (SQLite) with Kotlin Flow — the UI updates itself on every write
- `minSdk 26` (Android 8), `targetSdk/compileSdk 35`; the S21 FE runs
  far newer Android than that, so nothing is left out
- No network permission in `AndroidManifest.xml`

Project layout:

```
app/src/main/java/com/ledger/app/
  MainActivity.kt          Overview, account detail, dialogs (whole UI)
  data/LedgerEntities.kt   AccountEntity, LedgerEntryEntity, projections
  data/LedgerDao.kt        All SQL (balances, filters, cascades)
  data/LedgerDatabase.kt   Room database ("ledger.db")
  data/LedgerRepository.kt CRUD + CSV export + JSON backup/restore
  data/Money.kt            Paise parsing/formatting, date helpers
  ui/LedgerViewModel.kt    Screen state, filters, validation
app/src/test/.../MoneyTest.kt
```

## Build it

### Option A: Android Studio (easiest)

1. Install [Android Studio](https://developer.android.com/studio)
   (it bundles JDK 17 and downloads the Android 35 SDK on first run).
2. Open the `Android/` folder, let Gradle sync, then
   **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
3. The debug APK lands at `app/build/outputs/apk/debug/app-debug.apk`.

### Option B: Command line

Needs JDK 17 + Android SDK platform 35, then from this folder:

```powershell
./gradlew assembleDebug
```

The Gradle wrapper (8.9) is committed, so no local Gradle install is
needed — `./gradlew` downloads the distribution itself on first run.

### Release builds & GitHub Actions

`.github/workflows/android-release.yml` (repository root) builds a
release APK and publishes it as a **GitHub Release asset** — the APK is
never committed to git (see `.gitignore`). To cut a release:

1. Bump `versionCode` (must increase every release) and `versionName`
   in `app/build.gradle.kts`, and commit.
2. Tag and push: `git tag -a v1.0.1 -m "Ledger 1.0.1" && git push origin v1.0.1`
3. Actions builds `assembleRelease`, attaches `Ledger.apk` and
   `Ledger.apk.sha256` to the matching GitHub Release. Anyone can then
   download it from the repo's **Releases** page (or open the direct
   `releases/download/<tag>/Ledger.apk` link on the phone) and verify it
   with `sha256sum -c Ledger.apk.sha256`. Manual runs from the Actions
   tab only produce a workflow artifact, no Release.

**Signing:** release signing is configured in `app/build.gradle.kts` via
environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`) so no keystore or password ever lives in the repo.
Generate a keystore once (keep it and its passwords backed up outside
the repo — losing them means you cannot ship updates to existing
installs):

```powershell
keytool -genkeypair -keystore ledger-release.keystore -alias ledger `
  -keyalg RSA -keysize 2048 -validity 10000 `
  -dname "CN=Ledger, O=Personal, C=IN"
```

Then store them as repository secrets (**Settings → Secrets and
variables → Actions**): `ANDROID_KEYSTORE_BASE64` (the keystore file,
base64-encoded), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
`ANDROID_KEY_PASSWORD`. The workflow decodes the keystore when the
secret is present and builds a signed APK; without it, it builds an
unsigned release APK that Play-sideloading still accepts for testing
but that cannot be updated in place later.

## Install it on your Galaxy S21 FE

Debug APKs are signed with the debug key and install fine on your own phone:

1. Copy `app-debug.apk` to the phone (USB cable, or send it to yourself
   and open it from Downloads/My Files) — or, for a published release,
   open the GitHub Release's `Ledger.apk` asset link directly in the
   phone's browser (see *Release builds & GitHub Actions* above).
2. Tap the APK. On One UI, Android will ask to allow installs from that
   app (Files/Chrome) — allow it, then tap **Install**.
3. Or, with USB debugging on: `adb install app-debug.apk`.

There is no Play Store / account requirement; Play Protect may show a
one-time "install anyway" for sideloaded debug builds — that's expected.

## Everyday use

- **Overview** shows your total balance across accounts. `＋ New account`
  (bottom-right button) creates one with an optional opening balance.
- Tap an account to open its ledger: current balance up top, entries
  newest-first with green `+` credits, red `−` debits, and the running
  balance under each. Tap an entry to edit or delete it.
- **Search** matches entry details; **From/To** chips filter by local
  date (the whole "To" day is included). Clear resets both.
- Account ⋮ menu: rename/change opening balance, export CSV, delete
  (deletes its entries too, after confirmation).

## Not included yet (easy follow-ups)

- **App lock** (biometric/PIN) — the database file itself is app-private
  but unencrypted; SQLCipher could encrypt it if you ever want that.
- **Migrating existing web data**: export your PostgreSQL rows to this
  app's backup JSON format (`app`, `version`, accounts with
  `*_paise` fields) and use **Restore backup…** — or ask for a small
  converter script against your running backend.
- Home-screen widget, charts/categories — the web app didn't have these
  either, so they were out of scope for parity.
