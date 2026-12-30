# Cenima Split Archive Merge Instructions

These three ZIP files are designed to be extracted into the SAME repository folder, preserving their folder paths:

1. Extract `Cenima-website-server.zip` (creates `website-server/`).
2. Extract `Cenima-android.zip` (creates `android/`).
3. Extract `Cenima-root-files.zip` into that same folder (adds `.github/`, `render.yaml`, root README, deployment guide, QA and build scripts).

Expected combined layout:

```
repository-root/
  website-server/
    public/index.html
    private/administration.html
    src/index.js
    src/db.js
    package.json
    render.yaml
  android/
    settings.gradle.kts
    build.gradle.kts
    app/src/main/...
  .github/workflows/
  qa/
  render.yaml
  README.md
  DEPLOYMENT-GUIDE.md
```

The root `render.yaml` uses `rootDir: website-server` for a monorepo deployment. The nested `website-server/render.yaml` is for deploying the website/server folder as its own repository root.

The website and server are currently one same-origin application: the Node server serves `public/index.html`, the `/Administration_panel` route, APIs, Socket.IO, and signed media streams. Do not deploy `public/index.html` to a separate static host without separately configuring API/Socket.IO base URLs and CORS.

Android builds from the `android/` Gradle project. The root GitHub Actions workflow expects `SERVER_URL` to be configured as a repository Actions Variable and produces a debug APK artifact. A debug APK is for testing, not Play Store release distribution.

After extraction, verify each archive with `unzip -t` or `7-Zip > Test archive`. Each file is a standard ZIP with a normal `PK` header; no leading padding is used.
