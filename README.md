# Watch7 AirMouse — Wear OS Bluetooth HID Maus (Galaxy Watch 7 → Galaxy S25)

Dieses Projekt enthält die vollständige Standalone-Wear-OS-App für deine **Samsung Galaxy Watch 7** (Wear OS 5/6, One UI Watch), um dein **Samsung Galaxy S25** (Android 15/16, One UI) direkt per **Bluetooth HID** (ohne Companion-App auf dem Smartphone) mit Handbewegung und Daumen-Zeigefinger-Pinch zu steuern.

## 1. Direkt eine fertige APK-Datei bauen (2 Wege)

### Weg A: Ohne PC / ohne Android Studio über GitHub Actions (Empfohlen, ca. 2 Min.)
1. Erstelle auf [github.com](https://github.com/new) ein neues privates oder öffentliches Repository.
2. Lade alle Dateien aus dieser ZIP-Datei dort hoch (inkl. `.github/workflows/build-apk.yml`).
3. Öffne den Reiter **Actions** → **Build Galaxy Watch 7 APK** → **Run workflow**.
4. Lade nach ~2 Minuten unter **Artifacts** die fertige `app-debug.apk` direkt auf dein Galaxy S25 herunter.

### Weg B: Lokal mit Android Studio
1. Öffne diesen Ordner in **Android Studio** (Ladybug oder neuer).
2. Wähle **Build → Build Bundle(s) / APK(s) → Build APK(s)** oder führe im Terminal aus:
   ```bash
   gradle assembleDebug
   ```
3. Die fertige APK liegt unter `app/build/outputs/apk/debug/app-debug.apk`.

## 2. APK direkt vom Galaxy S25 auf die Galaxy Watch 7 installieren (WLAN-ADB)

1. Auf der **Galaxy Watch 7**: *Einstellungen → Info zur Uhr → Softwareinformationen* → **7× auf Softwareversion tippen** (Entwickleroptionen aktiviert).
2. Zurück zu *Einstellungen → Entwickleroptionen*:
   - **ADB-Debugging** aktivieren
   - **Kabelloses Debugging** aktivieren (beide Geräte im selben WLAN)
3. Auf dem **Galaxy S25**: Installiere **Wear Installer 2** oder **Bugjaeger** aus dem Play Store, gib IP & Port der Watch 7 ein und wähle die `app-debug.apk`.
   - Alternativ am PC:
     ```bash
     adb pair <WATCH_IP>:<PAIR_PORT>
     adb connect <WATCH_IP>:<CONNECT_PORT>
     adb install -r app-debug.apk
     ```

## 3. Mit dem Samsung Galaxy S25 koppeln & loslegen
1. Öffne **Watch7 AirMouse** auf deiner Galaxy Watch 7 und erteile die Bluetooth-Berechtigungen.
2. Tippe auf dein gekoppeltes **Samsung Galaxy S25** — die Uhr meldet sich sofort als native Bluetooth-Maus an.
3. **Hand bewegen** = Mauszeiger auf dem S25 · **Daumen + Zeigefinger zusammen (Pinch)** = Linksklick · **Doppel-Pinch** = Rechtsklick.
