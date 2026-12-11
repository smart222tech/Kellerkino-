# Kellerkino TV (WebView für Google TV)

## APK bauen – Variante A: Android Studio
1. Ordner in Android Studio öffnen (File > Open), Gradle-Sync abwarten.
2. Build > Build Bundle(s) / APK(s) > Build APK(s).
3. APK: app/build/outputs/apk/debug/app-debug.apk

## Variante B: GitHub (ohne Android Studio)
1. Ordner in ein neues GitHub-Repo pushen.
2. Tab "Actions" > "Build APK" > Artifact "kellerkino-debug-apk" herunterladen.

## Auf Google TV installieren
- "Downloader"-App oder `adb connect <TV-IP>` + `adb install app-debug.apk`
- Entwickleroptionen / Installation aus unbekannten Quellen am TV erlauben.

## Fernbedienung
- Cursor-Modus (Standard an): Pfeiltasten bewegen den Mauszeiger (wird beim Halten schneller),
  OK = Klick, am Bildschirmrand scrollt die Seite
- OK lange drücken (oder MENU-Taste): Cursor-Modus an/aus. Aus = normale Fokus-Navigation per D-Pad
- Standard ändern: START_IN_CURSOR_MODE in MainActivity.kt
- Bei eingeblendeter Bildschirmtastatur und im Video-Vollbild laufen die Tasten normal durch
- Zurück: Seite zurück, am Ende App beenden; im Vollbild-Video: Vollbild verlassen
- Play/Pause, Vor-/Zurückspulen: steuern das <video>-Element der Seite
