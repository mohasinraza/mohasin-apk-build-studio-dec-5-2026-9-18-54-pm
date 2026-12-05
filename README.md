# Mohasin APK Build Studio

Mohasin APK Build Studio is a native Kotlin & Jetpack Compose Android project management, GitHub Actions cloud compilation, AI-powered build error repair, and Appetize live preview studio.

## Key Capabilities

1. **Project Importer & Analyzer**
   - Import `.zip` (Android Gradle Projects or archives), `.apk`, and `.html` apps via Android Storage Access Framework (SAF).
   - Automatic detection of Gradle, AGP, Kotlin, SDK levels (`compileSdk`, `minSdk`, `targetSdk`), `AndroidManifest.xml`, `build.gradle(.kts)`, `packageId`, dependencies, file count, code lines, and project size.
   - Automatic immutable backup preservation in app-private storage (`backups/`) before any edits or AI patches.

2. **GitHub Cloud Build Engine**
   - Connects via GitHub Personal Access Token (`repo` + `workflow` scopes).
   - Creates private repositories, uploads project sources + `.github/workflows/mohasin-cloud-build.yml`, triggers Debug APK, Signed Release APK, or Signed `.AAB` builds, polls real-time status, retrieves failure logs, and downloads/exports built artifacts.

3. **AI Build Error Repair Engine (Gemini & Groq)**
   - Supports both **Google Gemini API** (`gemini-2.5-flash`) and **Groq API** (`llama-3.3-70b-versatile`) with separately encrypted user API keys.
   - Diagnoses Gradle, dependency, Kotlin, Java, AndroidManifest, XML resource, duplicate class, SDK, namespace, minSdk, missing file, invalid import, and configuration errors.
   - Patches files with backup preservation, records before/after diffs, commits fixes to GitHub, triggers a verification rebuild, and only marks repairs `VERIFIED_FIXED` after the subsequent build passes.

4. **Live Preview (Appetize)**
   - Upload `.apk` packages to Appetize API and launch interactive cloud device preview sessions directly inside the **Live** tab.

5. **File Manager & Build Diagnostics**
   - Folder browser, file name & code search, monospace code editor, modified file tracking, individual/full backup restoration, and 9-point Green/Yellow/Red build readiness checks.

---

## Setup Instructions

1. Open the project in **Android Studio** (Ladybug or newer, JDK 17+, Android SDK 36).
2. Let Gradle sync dependencies from `gradle/libs.versions.toml`.
3. Install and launch the app on an Android device or emulator (API 24+).
4. Open **Settings** (gear icon in top bar) inside the app to configure:
   - **GitHub Personal Access Token** (`repo`, `workflow` scopes)
   - **Google Gemini API Key** and/or **Groq API Key**
   - **Appetize API Token** (optional, for Live Preview)
   - **Release Signing Keystore** (optional, for Release APK / AAB)

---

## Building Debug APK

From the project root:

```bash
gradle :app:assembleDebug
```

Output path:
`app/build/outputs/apk/debug/app-debug.apk`

---

## Building Signed Release APK and AAB

### Option A — Local Gradle Signing
Configure signing environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) or pass Gradle properties:

```bash
# Signed Release APK
gradle :app:assembleRelease \
  -Pandroid.injected.signing.store.file=/path/to/release.keystore \
  -Pandroid.injected.signing.store.password=YOUR_STORE_PASS \
  -Pandroid.injected.signing.key.alias=upload \
  -Pandroid.injected.signing.key.password=YOUR_KEY_PASS

# Signed Release Android App Bundle (.AAB)
gradle :app:bundleRelease \
  -Pandroid.injected.signing.store.file=/path/to/release.keystore \
  -Pandroid.injected.signing.store.password=YOUR_STORE_PASS \
  -Pandroid.injected.signing.key.alias=upload \
  -Pandroid.injected.signing.key.password=YOUR_KEY_PASS
```

Outputs:
- Release APK: `app/build/outputs/apk/release/app-release.apk`
- Release AAB: `app/build/outputs/bundle/release/app-release.aab`

### Option B — Cloud Build via GitHub Actions
Add these encrypted secrets in your GitHub repository (**Settings -> Secrets and variables -> Actions**):
- `SIGNING_KEYSTORE_BASE64` (Base64-encoded `.jks` or `.p12` keystore; copyable from the app's Signing dialog)
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

Then run `.github/workflows/mohasin-cloud-build.yml` manually or from the **Build APK** tab in Mohasin APK Build Studio.
