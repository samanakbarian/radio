# Radiosyn

Android-app som synliggör de osynliga signalerna runt dig:

- **Radar** – alla sändare samlade, med uppskattat avstånd
- **WiFi** – nätverk, kanaler, kryptering och trängsel
- **Bluetooth** – enheter i närheten och gissad typ (AirTag, hörlurar, klockor …)
- **Mobilnät** – master, band, signal och avstånd via Timing Advance
- **Satelliter** – himmelskarta över GPS, Galileo, GLONASS, BeiDou
- **Trafik** – datatrafik live, DNS-insyn via lokalt VPN (vilken app kontaktar vilken server), data per app
- **Fält** – magnetfält från elektronik

Innehållet i krypterad trafik läses aldrig; bara öppna signaler och den egna telefonens adressuppslag visas.

## Bygga

Kräver JDK 17+ och Android SDK (API 35).

```bash
./gradlew assembleDebug
```

APK:n hamnar i `app/build/outputs/apk/debug/`. Kräver Android 10 eller senare.
