# NovaSwarm Android – Kézi ellenőrzési lista és korlátok

## Mi NEM ellenőrizhető emulátorban / CI-ben?

Az alábbi képességek valódi fizikai eszközt és valós hálózati környezetet igényelnek:

1. **Valódi kamera (CameraX + ZXing QR-olvasás):** fókuszálás, gyenge fényviszonyok, kijelzőről történő QR-beolvasás.
2. **Fizikai biometria (`BiometricPrompt`):** ujjlenyomat-olvasó / arcfelismerés viselkedése, `BIOMETRIC_STRONG` + `DEVICE_CREDENTIAL` visszalépés, valamint hardveres TEE kulcstárolás (`AndroidKeyStore`).
3. **Valódi router / mDNS / UPnP / CGNAT:** `_novaswarm._tcp` hirdetés átjutása VLAN/router szűrésen és Wi-Fi izoláción.
4. **Tailscale alkalmazás:** valódi `.ts.net` MagicDNS feloldás és háttérben futó VPN alagút.
5. **WireGuard `/32` split tunnel:** valós UDP handshake, roaming és akkumulátor-kímélő kivételek.
6. **Wi-Fi ↔ mobilnet váltás:** kapcsolat-átállás, backoff újrapróbálás és `Last-Event-ID` alapú SSE eseménypótlás valódi hálózatszakadás közben.
7. **Google-mentes ntfy / UnifiedPush kézbesítés:** disztribútor app (pl. `ntfy`) és műveletgombok (Jóváhagy, Elutasít, Vészleállítás) zárolt képernyőn.

## Rövid kézi tesztlista (valódi telefonon)

- [ ] **Párosítás:** generálj QR-kódot a webes felületen (*Rendszer és biztonság > Távoli elérés és telefonok*), olvasd be kamerával, ellenőrizd a szerver-ujjlenyomatot, majd hagyd jóvá az eszközt `pending` → `active` állapotra.
- [ ] **MinAppVersion ellenőrzés:** állítsd a szerveren a `minAppVersion` értéket magasabbra, és ellenőrizd a figyelmeztető üzenetet.
- [ ] **Kapcsolati lépcső:** kapcsold ki a Wi-Fi-t → ellenőrizd az átváltást Tailscale/WireGuard/Relé útvonalra, majd vissza LAN-ra.
- [ ] **Vészleállítás & Biometria:** aktiváld a **Vészleállítás** gombot (ellenőrizd a LOCKDOWN státuszt a widgeten és a csempén is), majd oldd fel **BiometricPrompt** step-up kihívással.
- [ ] **Jóváhagyások & SSE:** küldj egy jóváhagyási kérést, teszteld a Jóváhagy/Elutasít gombot az appban és az értesítésből.
- [ ] **WebView biztonság:** győződj meg róla, hogy külső originre mutató linkek nem nyílnak meg a belső WebView-ban.
- [ ] **Megosztás NovaSwarmba:** ossz meg egy URL-t vagy szöveget a böngészőből a NovaSwarm appba (`ACTION_SEND`).
