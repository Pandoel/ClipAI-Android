# ClipAI Android + AI backend

ClipAI is a starter Android project (Kotlin + Jetpack Compose) and a Python backend that:
- accepts a video file the user owns or is authorized to edit;
- transcribes speech with faster-whisper;
- ranks transcript windows as candidate highlights;
- renders 9:16 MP4 clips with optional burned-in subtitles;
- returns all clips in one ZIP archive.

## Important YouTube note
The app does **not** download or rip videos from YouTube. Paste a YouTube link only as a reference; to process it, import a copy of the video that you own or have permission to use. The backend accepts uploaded video files, not YouTube URLs. This avoids bypassing YouTube's access controls or relying on unauthorized extraction.

## Requirements
- Android Studio (recent stable), Android SDK 35, JDK 17
- Python 3.10+
- FFmpeg installed and available on PATH
- For AI transcription: a machine with enough RAM/CPU; first run downloads the Whisper model.
- For a public deployment, put the backend behind HTTPS and add authentication, upload limits, and storage cleanup.

## Run backend
```bash
cd backend
python -m venv .venv
# Windows: .venv\Scripts\activate
# macOS/Linux:
source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000
```
The default Whisper model is `base`. Set `WHISPER_MODEL=small` for better transcription (slower) or `tiny` for lower resource use.

## Run Android app
1. Open `android/` in Android Studio.
2. In `MainActivity.kt`, set `API_BASE_URL`:
   - Android emulator: `http://10.0.2.2:8000`
   - Physical phone on same Wi-Fi: `http://YOUR_COMPUTER_LAN_IP:8000`
3. Run on a device. Choose a local video, set clip length (30/45/60 sec), toggle subtitles and 9:16 crop, then tap **Generate clips**.
4. The result ZIP is saved in the app cache and can be shared from the app.

## Limitations of this starter
- Highlight ranking is a lightweight transcript-based heuristic, not a large generative AI model.
- Center crop is used for 9:16. Smart face tracking is not included.
- A long video can take several minutes. Processing runs on the backend, not on the phone.
- This is source code, not a signed APK. Build an APK from Android Studio after configuring the backend URL.


## Build APK using GitHub Actions (no laptop required)
1. Create a new GitHub repository (for example `ClipAI-Android`).
2. Upload the **contents** of this project ZIP to the repository root. The `.github/workflows/build-apk.yml` file must be included; make sure GitHub shows the `.github` folder.
3. Commit the files to the `main` branch.
4. Open the repository's **Actions** tab. If GitHub asks, enable workflows.
5. Select **Build ClipAI Android APK**, tap **Run workflow**, then **Run workflow** again.
6. Wait for the run to finish. Open the successful run and find **Artifacts** near the bottom.
7. Download `ClipAI-debug-apk`, extract it on your phone, then install `app-debug.apk`.

The APK build only packages the Android app. To generate real clips, the separate Python backend in `backend/` must also be deployed to a server and `API_BASE_URL` in `MainActivity.kt` must point to that backend's HTTPS address. The sample emulator URL is not usable from a physical phone.
