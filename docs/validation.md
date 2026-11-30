# AFK-Manager-Prüfung

Geprüft am 30. November 2026 mit JDK 21 gegen Cerberus TS `6be3006`, API-Snapshot `2.0.0-6be3006`.

- Eigenständiger Gradle-Build mit aktiver SHA-256-Abhängigkeitsprüfung und Quellen-JAR-Prüfung für 14 Abhängigkeiten.
- 30 JUnit-Tests: AFK-Regeln, fehlende Statusfelder, automatische/manuelle Rückkehr, Ausnahmen, verlorene/recycelte Sitzungen, Pausieren, Konfigurationswechsel, Abschalten, einzelne Move-Fehlschläge und begrenzte Wiederholungen, Query-Abfragen und JAR-Paketierung.
- Das tatsächlich gebaute JAR im echten Framework über die Upload-API installiert und ohne Neustart aktiviert; AFK-Channel angelegt, Away-/Idle-Clients verschoben, Query-Client, Framework-Musikbot und über die UID ausgeschlossenen externen Bot übersprungen.
- Echte Framework-Chatverarbeitung: `!afkreload` ohne Adminrecht verweigert; nach Freigabe `!afkstatus` zugänglich; `!afk` und Alias `!zurueck` bewegen nur den Absender.
- Browser: AFK-Gründe und frühere Channels aus echten Plugin-API-Daten, Desktop und 768/390/320 Pixel Breite, keine Browserfehler. Ungültiger Konfigurations-Reload behält die aktiven Regeln; korrigierte Datei lässt sich per Button laden.
- API ohne Token gesperrt; Lesetoken kann Status lesen, aber nicht neu laden. Deaktivierung entfernt Routen/Navigation; erneute Aktivierung erhält die Konfigurationsdatei.

Die Integration verwendet einen lokalen simulierten TeamSpeak-Query-Server; kein Produktivserver wurde verändert. Das TeamSpeak-Protokoll wurde gegen die mit dem TS6-Server ausgelieferte ServerQuery-Hilfe für `clientlist`, `clientinfo`, `clientmove` und `channelcreate` abgeglichen. Ein Hör-/Voice-Test ist für dieses Query-Plugin nicht erforderlich. Auf einem echten TS6-Server steht der abschließende Test mit dem jeweiligen Query-Rechtesatz noch aus.

Wiederholbar über `tools/AfkIntegration.java` und `tools/check-integration.mjs`, siehe README. Einzelprüfungen stehen in [integration-validation.json](integration-validation.json); JUnit-Berichte werden im CI als Build-Artefakt gespeichert.
