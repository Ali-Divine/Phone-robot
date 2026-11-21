# Phone Robot

An Android app that turns an old phone into an animated robot face. Runs face tracking, offline speech recognition, and custom eye animations entirely on-device. Tested on a Huawei Mate 10 Lite.

---

## What It Does

- **Interactive Face:** Animated eyes on screen that look around, blink, and react.
- **Vision:** Uses ML Kit to find faces through the front camera; the eyes follow you around the screen.
- **Voice Commands:** Uses Vosk for completely offline speech recognition to trigger local actions.
- **Chat (Optional):** Can route open-ended speech to a local LLM (like Ollama) or any API via a simple Python bridge.

```
[ Camera ] ─► Face Detection ─► Eyes follow face on screen
[ Mic    ] ─► Vosk STT       ─► Match command ─► TTS / Eyes reaction
                                     │
                                     └─► (Optional) LLM Backend
```

---

## Getting Started

### Prerequisites
- JDK 17
- Android SDK (min API 24)
- Python 3 (to download model weights)

### 1. Download Model Assets
Fetch the offline Vosk speech model and face detection weights into `app/src/main/assets/`:

```bash
python3 tools/fetch_speech_model.py
python3 tools/fetch_face_model.py
```

### 2. Build and Install

```bash
# Build APK
./gradlew :app:assembleDebug

# Install via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Offline Voice Commands

No internet connection required:

| Command | Behavior |
|---|---|
| `track me` | Eyes follow your face across the display |
| `look left` / `right` / `up` / `down` / `center` | Manually direct the eyes |
| `blink` / `wink` | Triggers eye animations |
| `sleep` / `wake up` | Closes eyes and turns off camera to save battery |
| `battery` / `time` | Reads out device status |
| `stop` | Centers eyes and cancels ongoing actions |

---

## Optional: LLM Chat Backend

If you say something that isn't a built-in command, the app can query an LLM server.

### 1. Run the Python Bridge
```bash
cd server
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
```

Edit `.env` to point to Ollama or an API:
```env
AI_BASE_URL=http://127.0.0.1:11434/v1
AI_MODEL=llama3.2
AI_API_KEY=none
ROBOT_API_TOKEN=make-up-a-secret-key
```

Start the server:
```bash
python -m server
```

### 2. Connect the Phone
In the app's settings menu:
1. Enable **Online AI**.
2. Enter your bridge URL and your secret token.
3. Save.