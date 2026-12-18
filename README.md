# Arthak

A private, offline-first expense tracker built with Kotlin, Jetpack Compose and Room. Your financial data stays on the phone. The only network use is checking and downloading app updates from this repository's GitHub Releases.

## Build locally

Use the committed Gradle wrapper:

```powershell
.\gradlew test
.\gradlew assembleDebug
.\gradlew assembleRelease
```

Release signing uses environment variables `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Debug builds use Android's default debug keystore.

## Signing key

Generate the keystore locally once and keep an offline backup:

```bash
keytool -genkeypair -v -keystore release.jks -alias arthak -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```

Store these values as GitHub Actions secrets, never in the repository:

- `KEYSTORE_B64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Releases

The repository is public because the app reads Releases without logging in. No secrets are in the code.

- Every push to `main` builds, tests, signs and publishes a **prerelease** named `dev-9.9.<run number>`. Dev builds are never marked "latest".
- Stable releases use tags such as `v1.4.0` and are the only releases marked "latest". Tags `v1.3.x` are rejected because `v1.3.0` is already published.
- Stable version codes use `MAJOR*10000000 + MINOR*10000 + PATCH`; dev builds use a reserved high band so testers on a stable install still receive them.
- Manual workflow runs build and verify an artifact but do **not** publish a Release or change the public download.
- The workflow refuses to run without signing secrets and verifies the APK with `apksigner` before upload.

## Install and updates

First install: download the APK from the Releases page and install it from your file manager. Allow "Install unknown apps" only for that source.

Afterwards, the app checks GitHub daily and on resume. The update source is pinned to the repository this build came from and cannot be changed from Settings. **Normal** (the default) uses GitHub's latest stable release endpoint, so dev builds cannot bury it; opt into **Developer** in Settings → App updates to also get dev builds. Normal shows one notification per new stable release; Developer shows one notification for each unseen newer release, stacked separately. Downloading is restricted to trusted GitHub Releases HTTPS hosts, capped at 100 MB, checked against the installed signing certificate and package name, required to have a higher Android version code than the installed app, and installed only through Android's own confirmation screen.

## Share with friends

Use this permanent link—it always opens the newest stable download without a GitHub login or GitHub page:

```text
https://chaitanyaa04.github.io/Arthak/
```

It is served from a public GitHub Pages site with a plain landing page, so chat apps and in-app browsers never land on a blank screen. The page links directly to `Arthak-latest.apk` and the checksums. The app also has **Settings → App & help → Share Arthak** to send the same link.

## Themes

System, Paper (light), OLED (pure black) and Soft Dark (charcoal) are available in Settings. All four chips stay reachable on narrow screens; System dark uses Soft Dark, and OLED Black keeps a true black background with lighter card surfaces, outlines and secondary text so controls stay distinguishable. Appearance also controls balance signs and the daily safe-to-spend card, which is off by default. Budget and safe-to-spend bars are filled bars with a visible track and a pace marker.

## Home

Home shows **Today’s balance** or **Month balance** with a corner toggle. Positive balances stay unmarked; negatives are red and can use `−₹…` or `(₹…)` from Settings → Appearance. In Month view, tap a day to open that day’s entries.

## Quick entry

The centre **+** opens a compact head chooser first — a fixed-height strip with a pinned `...` for the full tray. The full tray has **Most used**, then icon-led groups such as **Daily needs**, **Getting around**, **Home & bills**, **Fun & leisure**, **Health & care**, **Learning & work** and **Other**, with **+ New** last. Pick one and the entry sheet opens with that head already selected and highlighted; the amount field stays unfocused until you tap it. The chosen head stays visible in the quick strip. Fresh installs get fewer, broader default heads with clearer names; old heads and transaction history stay available. Head is required (`Head` with a red `*`). Transfers skip the head step, and the compact Expense / Income / Transfer switch keeps the sheet height uniform. The sheet opens partway so the header delete control is reachable, can be dragged up for more details, and stays anchored when the keyboard opens.

Under **More details**, the **For** row holds people, occasion groups and **Event** tiles together. A group only filters the people shown; an Event only links the entry and never filters people. Breakdown is under **Bill breakdown**, with **Items**, **Adjustments** and a live **Total**. Recent entries refill the full breakdown, including item lists, not just the amount.

## Splits and events

An expense can involve several people at once. Under **For**, choose **Me** for only you, **Note** to remember who was there with no dues, or **Owe** to give each person a share (`0` is allowed; **Equal split** resets shares). New and edited entries save as **one ledger row** with the shares in metadata. Older multi-row splits keep working and become one row only when edited; deleting or undoing still moves the whole split together. Split metadata is stored in the existing bill JSON, so old databases and backups keep working. Repeats are not created for custom splits, so a future occurrence can never silently collapse into one row.

The visible word is **Event**; internal database and backup keys stay Trip-based for compatibility. The **Budgets** tab keeps a monthly budget and a daily Safe today guide. Safe today uses only the Limit heads turned on for it: **Planned** spreads the sum of their Limits across the days in the month, while **Adjusted** spreads the sum of what is left in each counted head across the remaining days. The Month tab splits the budget into Bills, Limits and Everything else; the Day tab shows each head's balance and lets you turn Limit heads on or off directly.

## Credit cards

Open a card → **Edit** → **Billing cycle** to set the statement day and due date. Statements are rebuilt from the card's transactions with the latest saved statement day, so changing the cut-off recalculates recent and open cycles and spend after the new cut-off moves to the current period. There is no status to maintain. The card tile leads with the current open-cycle balance, shows a settlement line when closed statements are unpaid (with its due date and status) and keeps total outstanding quiet underneath. **Pay bill** opens a transfer into the card with the last-used source account and the full bill prefilled; a due-soon warning also opens the transfer sheet. A payment lowers the balance and clears the oldest bill first; overpaying leaves a credit on the card. Enter an optional **Minimum due** in a statement to add a minimum chip to the transfer sheet. Reminders are optional per card (three days before by default), pick up later unpaid statements, and show no amount on the lock screen.

## Payment prompts

Add the payment apps you use under Settings → Payment reminders. Arthak only notices *which* of those apps was opened; it never reads notification text, SMS, screens, contacts or amounts. It asks **Expense / Income / Wrong call**, opens the head tray, then an empty entry sheet so you type the amount and merchant yourself. Nothing is saved automatically from a notification. Quiet mode checks about every 15 minutes; Instant mode asks sooner and shows a small status notification.

## Data safety

- Backups are encrypted locally with AES-256-GCM using your passphrase and include the Recycle Bin, change history and person profile photos. The passphrase is stored in Android Keystore on this device so automatic daily backups can run in the background; App Lock still asks before you change it. Restore previews and validates the file before asking for confirmation, and makes an app-private safety snapshot first. If a backup folder and passphrase are configured, an encrypted copy is saved there too and restore stops if that copy cannot be written.
- Deleted transactions go to a local Recycle Bin. Removing an account archives it and moves its ordinary transactions there, while settlement records stay so settled debts keep their money trail; restoring recreates a missing account if needed.
- Settings → Change history shows a small local log of edits, deletions and restores. Removing a split row during an edit also goes through the Recycle Bin. Removing a person scrubs their share from split metadata so no uncollectable balance is recreated.
- Accounts support Bank, Cash, UPI, Wallet, Credit card and short custom types. Archived accounts are hidden from pickers but their past transactions are kept.
- Heads can be reordered, hidden, renamed and re-iconed under Settings → Expense & income heads. Hidden heads stay in past transactions but leave the pickers. Settings is grouped as Look & safety, Entry & reminders, Your data and App & help.

## Flavors

The old `standard` / `autofill` flavors were removed. The main build workflow is the only supported build.

## Roadmap

See [ROADMAP.md](ROADMAP.md) for shipped work and the remaining queue.
