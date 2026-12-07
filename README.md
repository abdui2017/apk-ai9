# Cloudy AI

Android app (Capacitor + wllama/llama.cpp in the WebView).

- Chat: pick the model at the top, streaming text, files, pictures (text-only models cannot read them), code boxes with copy and HTML preview.
- Models: downloads stream into the app's own storage with a progress bar (pause, resume, cancel), built-in library, an Uncensored section (abliterated and Dolphin models, plus live results from Hugging Face), search, add your own by repo name, .gguf link, or a file from the phone.
- Cloud: make an API key tied to a downloaded model, tap Copy code to get a ready-made HTML chatbot with the key inside, start the server, and open that HTML on another device on the same Wi-Fi. Also works with OpenAI-style apps: POST /v1/chat/completions.

## Build the APK on GitHub
1. Put the files from this folder (not the zip) in your repo, branch main. Make sure `.github/workflows/build-apk.yml` is there.
2. Actions tab > Build APK > Run workflow.
3. When it turns green, open the run and download the `cloudy-ai-apk` artifact (a zip). Unzip it.
4. Install `app-debug.apk` on the phone (allow "Install unknown apps" when asked).

## Notes
- Models run on the phone's CPU, so keep them small. The half-device check uses reported RAM and storage.
- One model answers at a time. Keep the app open while the server is on.
- Untested: written without a device or build environment. If the build fails, send me the error from the Actions log.
