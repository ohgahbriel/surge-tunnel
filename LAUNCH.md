# Surge Tunnel — Play Store Launch Runbook

App ID: `com.surgetunnel.app` · Current build: v1.1.0 (versionCode 2) · Signed AAB built by CI.

This is the end-to-end checklist to get the app live. Steps marked **(you)** must be done by
hand in a browser/console — Google does not allow them via API for a first release. Steps marked
**(automated)** are already wired into CI.

---

## 0. Status at a glance

| Piece | State |
|-------|-------|
| Signed release AAB | ✅ Built & verified (`jarsigner` OK). Artifact: GitHub Actions → run on `main` → `surge-tunnel-release` |
| Keystore secrets in CI | ✅ `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` set |
| CI build → AAB → publish workflow | ✅ Exists (`.github/workflows/build.yml`) |
| **Auto-publish to Play** | ❌ **Skipped** — `PLAY_STORE_SERVICE_ACCOUNT_JSON` secret not set |
| **Live privacy-policy URL** | ⚠️ `surgetunnel.app` does **not** resolve. Interim pages added under `docs/` (GitHub Pages) |
| Play Console app registered | ❓ **(you)** — required before anything publishes |
| First AAB uploaded manually | ❌ **(you)** — Google requires the first release by hand |

---

## 1. ⚠️ Read this first — Play policy risk

The app's marketing strings explicitly frame it as **evading carrier tethering detection**:
"use your phone's data on your computer **without your carrier knowing**", "hides tethering from
**deep packet inspection**", "**Bypass Carrier Detection**", "TTL Cloaking", "User-Agent Spoofing".

Google Play's **Device and Network Abuse** policy can reject apps presented as circumventing
carrier/network controls. The app's *function* (sharing your own data plan to your own devices)
is fine; the **wording** is the risk. Before submitting:

- The store listing in `store-listing/` is already written in **policy-safe** language (personal
  tethering / proxy for your own devices). Use it as-is.
- Consider softening the in-app onboarding/paywall strings in
  `app/src/main/res/values/strings.xml` (the `onboarding_*`, `feature_bypass`, `bypass_*` keys)
  to match. They are not required to ship, but reviewers can read them.
- Be accurate and conservative in the Data Safety form and the app-content declarations.

---

## 2. Host the legal pages **(you — 2 min)**

`PRIVACY.md`/`TERMS.md` point at `surgetunnel.app`, which is unregistered. Two options:

**A. Use the included GitHub Pages site (fastest).** Pages-ready HTML is in `docs/`.
Enable it: repo **Settings → Pages → Source: Deploy from branch → `main` / `/docs`**, or run:

```bash
gh api -X POST repos/ohgahbriel/wifishare/pages -f "source[branch]=main" -f "source[path]=/docs"
```

Live URLs become:
- Privacy: `https://ohgahbriel.github.io/wifishare/privacy.html`
- Terms:   `https://ohgahbriel.github.io/wifishare/terms.html`

**B. Register `surgetunnel.app`** and host there, then set it as a Pages custom domain.

Either way, the in-app buttons in `PaywallActivity.kt` (lines 53/57) and the share text in
`SettingsActivity.kt` still point at `surgetunnel.app`. If you go with option A, update those 3
URLs and rebuild so the in-app links aren't dead.

---

## 3. Create the app in Play Console **(you)**

1. Google Play Console → **Create app**. Package name **must** be `com.surgetunnel.app`.
2. Complete **Store listing**:
   - Title / short / full description → copy from `store-listing/`.
   - Graphics (you must provide): app icon 512×512, feature graphic 1024×500,
     min. 2 phone screenshots.
   - Privacy policy URL → the URL from step 2.
3. **App content** declarations (left nav → Policy → App content):
   - Privacy policy URL (same as above).
   - **Data safety** → use the answers in §5.
   - **Content rating** questionnaire → utility app, no objectionable content (likely Everyone).
   - Target audience → 18+ (utility; avoids child-policy overhead).
   - Ads → No (no ad SDKs present).
   - Government apps / Financial / Health → No.
   - **Foreground service** declaration → type `dataSync`, used to keep the proxy connection
     alive while the user shares their connection.

---

## 4. Create the subscription products **(you)**

The code (`BillingManager.kt`) queries these exact product IDs — create them under
**Monetize → Products → Subscriptions** with matching IDs or billing will return nothing:

| Product ID | Plan | Notes |
|------------|------|-------|
| `surge_tunnel_monthly` | Monthly | Add a 14-day free trial offer |
| `surge_tunnel_yearly`  | Yearly  | Add a 14-day free trial offer; price below 12× monthly |

---

## 5. Data Safety form answers

Based on the actual permissions and `PRIVACY.md`:

- **Does the app collect or share user data?** Yes (minimal).
- **Collected:**
  - *Purchase history* — subscription status. Purpose: account management / app functionality.
    Not shared. Processed via Google Play Billing.
  - *Crash logs* — only if the user opts in via Google Play. Purpose: analytics / stability.
  - *App installation ID* (randomly generated) — Purpose: app functionality (subscription
    verification). Not linked to identity.
- **NOT collected:** browsing history, web traffic content, IP addresses of sites visited,
  name/email/PII, location, device identifiers (IMEI/serial), connection logs.
- **Is data encrypted in transit?** Yes.
- **Can users request deletion?** Data is local to the device; uninstalling removes it.

Permissions in the manifest: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`,
`ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `POST_NOTIFICATIONS`, `BILLING`. No location,
contacts, storage, or device-ID permissions — keep the Data Safety form consistent with that.

---

## 6. First release — manual upload **(you)**

Google requires the first AAB to be uploaded by hand before the API can take over.

1. Download the latest signed AAB: Actions → latest `main` run → artifact `surge-tunnel-release`
   → `app-release.aab`. (A copy is already at `_dist/app-release.aab` locally.)
2. Play Console → **Testing → Internal testing → Create new release**.
3. Upload `app-release.aab`. Release notes are in `whatsnew/whatsnew-en-US`.
4. Add testers, save, **review**, and **roll out** to internal testing.
5. Install via the opt-in link on a test device and confirm proxy + billing (use a Play
   license-test account so the trial/subscription flow runs without real charges).

---

## 7. Turn on auto-publish **(you create the key → I wire it up)**

Once step 6 succeeds, every push to `main` can ship to the internal track automatically. The
workflow step already exists; it only needs the service-account secret.

1. Google Cloud Console → create a **service account**; enable the **Google Play Android
   Developer API** on that project.
2. Create a **JSON key** for the service account and download it.
3. Play Console → **Users and permissions → Invite new user** → the service account email →
   grant **Release** access (release manager) for this app.
4. Add the key as a repo secret (this is the missing piece):

   ```bash
   gh secret set PLAY_STORE_SERVICE_ACCOUNT_JSON -R ohgahbriel/wifishare < service-account.json
   ```

5. Push to `main` (or run the workflow manually). The **Publish to Google Play (internal track)**
   step will now run instead of skipping.

> Hand me the JSON and I'll run step 4 and trigger the workflow for you.

---

## 8. Promote to production **(you)**

Internal → Closed (optional) → **Production**. First production review for a new app +
proxy/networking category can take several days. Keep the listing wording policy-safe (§1).
