# Cerberus AFK-Manager

Kotlin-Plugin für [Cerberus TS](https://github.com/Cerberus-Labs-Technologies/Cerberus-TS-Framework), API 2.0, JDK 21. Verschiebt inaktive oder abwesende Voice-Clients in einen AFK-Channel und kann sie bei erneuter Aktivität zurückbringen. Entwickelt von Cerberus Labs.

## Installation

1. Unter **Actions → Build plugin → erfolgreicher Lauf → Artifacts** `plugin-Linux` oder `plugin-Windows` herunterladen und entpacken. Beide enthalten dasselbe JVM-Plugin für JDK 21.
2. `afk-manager-1.0.0.jar` im Framework unter **Plugins** hochladen und aktivieren. Ein Neustart ist nicht nötig. Bei einem Update zuerst das alte Plugin deaktivieren/löschen; sein Datenverzeichnis bleibt erhalten.
3. Nach spätestens zehn Sekunden ist der Manager aktiv. Standardmäßig nutzt er einen eindeutig benannten Channel `AFK`. Falls keiner existiert, legt er diesen als permanenten Channel an. Eine feste `channel.id` hat Vorrang; fehlt diese ID, meldet das Plugin einen Fehler und erstellt keinen Ersatz.
4. Framework-eigene Musik-/Videobots und Query-Clients werden automatisch übersprungen. Externe Bots mit ihrer TeamSpeak-UID oder Servergruppe unter `ignore` ausnehmen.

Es werden keine vorhandenen Channels oder Gruppen bearbeitet oder gelöscht. Das Framework muss mindestens den veröffentlichten API-Stand `2.0.0-6be3006` unterstützen.

## Verhalten

- Ab **15 Minuten** TeamSpeak-Inaktivität oder bei gesetztem **Abwesend**-Status verschiebt der Manager den Client. Die Regel für deaktivierten Ton ist optional; ein stummes Mikrofon allein löst nichts aus.
- Prüfung alle **10 Sekunden**, unabhängig von `events.poll.interval.ms` des Frameworks. Es wird `clientlist -uid -times -away -voice -groups` abgefragt. `client_idle_time` wird als Millisekunden verarbeitet; die Konfiguration verwendet Sekunden. Inaktivität ist die vom TeamSpeak-Server gemeldete Aktivität, keine systemweite Maus-/Tastaturerkennung.
- Vor jedem Verschieben wird die aktuelle UID, Sitzung und Channel-Zugehörigkeit erneut geprüft. Fehlschläge betreffen nur den jeweiligen Client und werden frühestens nach 60 Sekunden erneut versucht. Der Webstatus zeigt Fehler an.
- Automatische Rückkehr nach frühestens **30 Sekunden**, sobald alle aktivierten AFK-Auslöser aufgehoben sind. Fehlende Statusfelder werden nicht als Aktivität interpretiert. `return-on-activity: false` deaktiviert die automatische Rückkehr.
- `!afk` bleibt manuell AFK bis zu `!back` oder einem manuellen Channelwechsel. `!back` kehrt auch bei deaktivierter Automatik zum gespeicherten Channel zurück. Nach einer Rückkehr oder einem erkannten manuellen Channelwechsel pausiert die Automatik für diesen Client 60 Sekunden.
- Nur erfolgreich vom Plugin verschobene Clients erhalten einen Rückkehr-Channel. Bereits im AFK-Channel befindliche Nutzer werden nicht automatisch herausgezogen. Manuelle Channelwechsel werden respektiert. Fehlt der frühere Channel oder fehlen Move-Rechte, bleibt der Nutzer im AFK-Channel und der Fehler wird gemeldet.
- Rückkehrdaten gelten für die aktuelle Verbindung. Nach Query-Neuverbindung, Plugin-Deaktivierung oder Bot-Neustart werden sie verworfen. Das Plugin verschiebt beim Ausschalten keine Benutzer; vorhandene AFK-Clients können ihren Channel manuell wechseln.

## Konfiguration

Die Datei wird bei der ersten Aktivierung nach **`data/plugins/afk-manager/config.yml`** geschrieben (bei abweichendem Framework-Datenverzeichnis entsprechend dort). Bestehende Dateien werden bei Uploads nicht überschrieben. Neue Regeln werden über `!afkreload` oder den Button auf der Plugin-Webseite geladen; ungültige Werte lassen die laufenden Regeln unverändert.

```yaml
enabled: true
channel:
  id: 0
  name: AFK
  create-if-missing: true
idle-seconds: 900
move-when-away: true
move-when-output-muted: false
return-on-activity: true
return-grace-seconds: 30
check-interval-seconds: 10
ignore:
  channel-ids: []
  server-group-ids: []
  unique-ids: []
```

`idle-seconds: 0` deaktiviert nur die Inaktivitätsregel; andernfalls sind 60–604800 Sekunden zulässig. Prüfintervalle: 5–300 Sekunden. `enabled: false` pausiert automatische Moves und `!afk`; `!back` bleibt verfügbar. Ausnahmen gelten für automatische Moves und `!afk`. Bei konfigurierten Gruppenausnahmen werden Clients ohne auswertbare Gruppenangabe vorsorglich übersprungen.

## Befehle und Rechte

| Befehl | Wirkung | Framework-Berechtigung |
| --- | --- | --- |
| `!afk` | Eigenen Client in den AFK-Channel verschieben | Keine zusätzliche |
| `!back` / `!zurueck` | Zum vorherigen Channel zurückkehren | Keine zusätzliche |
| `!afkstatus` | Zustand und aktuellen Fehler anzeigen | `afkmanager.admin` |
| `!afkreload` | Konfiguration prüfen und neu laden | `afkmanager.admin` |

Der Tabellenpräfix `!` entspricht dem Framework-Standard; bei geändertem Befehlspräfix gilt dieser. Die lokale Framework-Konsole kann `afkstatus` und `afkreload` ohne `!` ausführen. Persönliche Befehle benötigen einen verbundenen TeamSpeak-Client. Admin-Befehle nutzen das Framework-Rechtesystem, nicht automatisch eine gleichnamige TeamSpeak-Gruppe.

Der Query-Account benötigt `b_virtualserver_client_list`, ausreichende Channel-Abonnementrechte, `b_client_info_view` und genügend `i_client_move_power` für die jeweiligen Nutzer. Zur optionalen Erstellung des permanenten Channels zusätzlich `b_channel_create_permanent` sowie die vom Server verlangten Channel-Erstellungsrechte. Channel-Passwörter und Move-/Join-Beschränkungen können eine Rückkehr verhindern; ein bestehender ungeschützter AFK-Channel ist am einfachsten.

## Webinterface

Der Menüpunkt **AFK-Manager** zeigt Verbindung, Regeln, letzte Prüfung und die vom Plugin verschobenen Clients mit Grund und vorherigem Channel. Aktualisierung alle fünf Sekunden. Die Seite funktioniert auf Desktop und Mobilgeräten; das Plugin selbst funktioniert auch ohne aktiviertes Webinterface.

| API | Zweck | Token-Scope |
| --- | --- | --- |
| `GET /api/plugins/afk-manager/status` | Status und verwaltete Sitzungen | `GET /api/plugins/*` |
| `POST /api/plugins/afk-manager/status/reload` | Konfigurationsdatei neu laden | `POST /api/plugins/*` |

Beide Routen verwenden die Token-Authentifizierung des Frameworks. Der Web-Reload wird über den Token-Scope autorisiert, Chat-Adminbefehle über `afkmanager.admin`.

## Build und Tests

```sh
./gradlew clean build verifyIdeSources
```

Unter Windows: `.\gradlew.bat clean build verifyIdeSources`. Ergebnis: `build/libs/afk-manager-1.0.0.jar`. Das JAR enthält keine Framework-, Kotlin- oder Testklassen; die Laufzeit stellt sie bereit. API-Abhängigkeit und Quellen sind auf einen veröffentlichten Snapshot mit SHA-256-Prüfung festgelegt.

JUnit prüft Regeln, Rückkehr, Ausnahmen, wiederverwendete Client-IDs, Wiederverbindung, Fehlerbehandlung, Befehle, Konfiguration und JAR-Paketierung. CI führt Build, Tests und IDE-Quellenprüfung auf Linux und Windows aus. IntelliJ: als Gradle-Projekt mit JDK 21 importieren, anschließend **Reload All Gradle Projects**.

Zusätzlich lässt sich das gebaute JAR mit dem echten Framework und einem isolierten simulierten Query-Server prüfen:

```sh
# JDK 21 und eine installierte Playwright-Laufzeit samt Chromium erforderlich.
node tools/check-integration.mjs /pfad/zum/framework/build/install/cerberus-ts/lib /pfad/zum/framework/web/node_modules/@playwright/test/index.mjs
```

`JAVA_HOME` wählt das JDK; `CERBERUS_BROWSER` kann auf eine Chromium-Datei zeigen, `AFK_TEST_PORT` ändert den lokalen Testport 5181. Das Harness verbindet sich mit keinem externen TeamSpeak-Server. Es prüft Upload/Aktivierung, Regeln, Chatrechte und echte Chatbefehle, Rückkehr, Webanzeige, Tokenrechte, Reload und Deaktivierung. Ergebnisse: [Prüfprotokoll](docs/validation.md).

MIT-Lizenz. Ausgangspunkt: Cerberus TS Plugin Template.
