# Novel Reader

Android web-novel reader with Japanese text-to-speech.

## Current first version

- Load a web page URL into a built-in WebView and extract visible page text.
- Paste or edit novel text manually.
- Read text aloud with the Android system TextToSpeech engine.
- Play, pause, resume, and stop.
- Adjust speech rate and text size.
- Save the last text and settings locally on the device.

## Build

GitHub Actions builds a debug APK on every push to `main`.

Open the **Actions** tab, select **Build Novel Reader APK**, and download the `NovelReader-debug-apk` artifact from a successful run.

## Notes

Some novel websites block embedded viewing, require login, or render text dynamically. For those sites, copy the novel text into the app manually. Use only websites and content you are authorized to access.

The app currently uses the Japanese voice installed on the Android device. Additional voice engines and novel-specific pronunciation dictionaries can be added in later versions.
