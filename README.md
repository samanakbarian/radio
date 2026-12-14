# Radiosyn

Android-app som synliggör de osynliga signalerna runt dig:

- **Radar** – alla sändare samlade, med uppskattat avstånd. Allt går att trycka på för en detaljvy: vad en domän gör och vilka appar som använder den, vad en app pratar med, satelliters avstånd och bana, routerråd, Bluetooth-rådata och mastens mätvärden
- **Skydd** – spårarvakt i bakgrunden som larmar om en okänd AirTag, Tile, SmartTag eller Google-spårare följer med dig; "varmare/kallare" för att hitta den; spärr av kända annons- och spårningstjänster; integritetsrapport per företag och app
- **WiFi** – nätverk, kanaler, kryptering och trängsel
- **Bluetooth** – enheter i närheten och gissad typ (AirTag, hörlurar, klockor …)
- **Mobilnät** – master, band, signal och avstånd via Timing Advance
- **Satelliter** – himmelskarta över GPS, Galileo, GLONASS, BeiDou
- **Trafik** – datatrafik live, DNS-insyn via lokalt VPN (vilken app kontaktar vilken server), data per app
- **Historik** – enheter över tid, nya och vanliga WiFi-nät, statistik dag för dag (sparas lokalt i 30 dagar)
- **Fält** – magnetfält från elektronik

Innehållet i krypterad trafik läses aldrig; bara öppna signaler och den egna telefonens adressuppslag visas. All historik stannar i telefonen.

En webbdemo med simulerad data finns i `demo/index.html`.

## Bygga

Kräver JDK 17+ och Android SDK (API 35).

```bash
./gradlew assembleDebug
```

APK:n hamnar i `app/build/outputs/apk/debug/`. Kräver Android 10 eller senare.
