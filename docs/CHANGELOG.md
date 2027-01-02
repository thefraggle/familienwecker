# Changelog

*[🇺🇸 English Version](CHANGELOG.en.md)*

## 2.3.14 – 2027-01-02
• Start-Fix (Android): Behebt einen sofortigen Absturz beim App-Start in v2.3.13.
• 1-Klick-Plan-Import aus dem Web-Rechner: Morgenpläne von familienwecker.de lassen sich per Link oder Zwischenablage direkt übernehmen.
• Stiller Hintergrund-Wecker-Sync: Änderungen an Zeiten, Puffer oder Urlaub aktualisieren Zweitgeräte automatisch im Hintergrund.

## 2.3.13 – 2027-01-02
• 1-Klick-Plan-Import aus dem Web-Rechner: Auf familienwecker.de berechnete Morgenpläne lassen sich jetzt per Link oder Zwischenablage direkt in die App übernehmen – inkl. Profilauswahl für bis zu 6 Personen.
• Stiller Hintergrund-Wecker-Sync: Änderungen an Zeiten, Puffer oder Urlaub auf einem Gerät aktualisieren die Systemwecker auf Zweitgeräten automatisch im Hintergrund – auch wenn Benachrichtigungsbanner stummgeschaltet sind.
• Stärkerer Missbrauchsschutz & Wartung: Zusätzliches IP-Rate-Limiting beim Familienbeitritt, Client-seitiges Firebase App Check sowie Bereinigung ungenutzter interner Hilfsklassen.

## 2.3.12 – 2026-12-29
• Zuverlässigere Wochentags-Planung: Freie Zwischentage ohne eigenes Tagesprofil werden auf iOS und Android einheitlich als pausiert erkannt, sodass der nächste aktive Wecktag zuverlässig im Voraus geplant wird.
• Sicherere Kontoverwaltung: Schlägt eine Kontolöschung fehl oder erfordert eine erneute Anmeldung, bleiben Familiensynchronisation und Push-Benachrichtigungen unterbrechungsfrei aktiv.

## 2.3.11 – 2026-12-26
• Aufgeräumtes Design & Einstellungen: Einheitliche Abstände, klarere Profil-, Sprach- und Urlaubsauswahl sowie direkte Kontolöschung in der App.
• Schnellerer Einstieg: Neue Mitglieder starten mit aktiven Werktagen (Mo–Fr), Karten zeigen aktive Tage & Weckzeiten und die Zeitwahl bietet ein Uhrenrad.

## 2.3.10 – 2026-12-23
• Einheitliche Weck- & Schlummerlogik: iOS und Android planen Profile ohne einzelne Wochentags-Einstellungen sowie aktive Schlummer-Zeiten nun vollständig identisch.
• Datenschutz & Support: Automatische 12-Monats-Bereinigung für Feedback-Daten im Backend ergänzt und alle Support-Kontakte auf hey@goork.de vereinheitlicht.

## 2.3.9 – 2026-12-21
⚡ Speicher & Sicherheit:
• Sparsamerer Arbeitsspeicher: Die Onboarding-Grafiken und die Panda-Animation benötigen unter Android und iOS deutlich weniger RAM und geben Cache beim Wechsel in den Hintergrund automatisch frei.
• Kleinere App & aktuelle Sicherheitspakete: Optimierte Code-Schrumpfung (R8) unter Android, vereinheitlichte Support-Kontaktadresse sowie aktualisierte Sicherheitsabhängigkeiten im Backend und den Release-Tools.

## 2.3.8 – 2026-12-17
🔒 Sicherheit & Wartung:
• iOS Firebase-Sicherheitsupdate: `firebase-ios-sdk` auf `12.19.3` angehoben (Schutz vor kompromittierten eMudhra-CA-Zertifikaten in Cloud Firestore; kompatibel mit `GoogleSignIn-iOS`).
• Play-Integrity-Härtung: `verifyIntegrityToken` erzwingt nun eine gültige Nonce (16–128 Zeichen) mit serverseitigem Single-Use-Replay-Schutz (`_integrity_nonces`, 15 Min. TTL).
• Code- & Doku-Bereinigung: Verbleibende direkte Farbwerte unter Android in zentrale Theme-Tokens (`Color.kt`) ausgelagert sowie `README.md`, `ARCHITECTURE.md` und Store-Dokumentation vereinheitlicht.

## 2.3.7 – 2026-12-16
• Verlässlicher Schlummer-Modus: Ein laufender Snooze bleibt auch nach einem Handy-Neustart erhalten, und wer während der Schlummerpause aufsteht und stoppt, bekommt sofort den nächsten regulären Wecktag geplant.
• Smarter Wochen-Vorlauf: Ist dein eigener Wecker heute pausiert, plant FamWake deinen nächsten aktiven Wecktag im Voraus – unabhängig von späteren Weckzeiten der Familie – und nutzt zuverlässig deinen gewählten Weckton.

## 2.3.6 – 2026-12-10
• Zuverlässige Familienprofile: Mitglieder mit komplettem 7-Tage-Plan lassen sich noch verlässlicher speichern, Profile auf einem neuen Handy übernehmen und Kinderprofile von jedem Elterngerät pflegen.
• Verständliche Hinweise: Meldungen bei fehlenden Rechten oder Funkpausen sind klar und alltagsnah formuliert.
• Schneller Tage kopieren: „Auf andere Tage kopieren“ sitzt direkt unter den Tageszeiten – mit 1-Tipp-Auswahl für Mo–Fr, Sa–So und alle Tage.

## 2.3.5 – 2026-12-09
✨ Neu & Verbessert:
• Zuverlässigere Weck- & Nachtschicht-Planung: Zeitfenster über Mitternacht hinweg, freie Zwischentage (bis zu 7 Tage im Voraus) sowie Sommer-/Winterzeitwechsel werden auf Android und iOS einheitlich berechnet; unter Android schützt der Klingelbildschirm zuverlässig vor versehentlichem Wegwischen ohne Folge-Alarm.
• Schnellere Offline-Bedienung & nahtloser Sync: Änderungen an Mitgliedern, Reihenfolgen, Pausen und Urlaubszeiten greifen sofort lokal ohne Wartezeit, synchronisieren im Hintergrund und schützen lokale Daten dauerhaft bei App-Updates und Geräte-Neustarts.
• Verlässlichere Push-Mitteilungen & Abend-Erinnerungen: „Bad ist frei!“-Mitteilungen nennen auf allen Geräten den Absender mit eigenem Hinweiston, Änderungen an Kinderprofilen informieren verbundene Eltern zuverlässig und Abend-Erinnerungen setzen nach Urlaubsende automatisch wieder ein.
• Klarere Sprache & vollständige Übersetzungen: Korrekte Sprachwahl für Bestätigungs- und Passwort-Mails (inkl. Systemsprache, Norwegisch, Chinesisch und Dialekten), fehlerfreie Einladungs- und Verifizierungstexte sowie vollständig übersetzte Bedienungshilfen in allen 26 Sprachen.
• Barrierefreiheit, Kontraste & Bedienkomfort: Deutlich höhere Lesbarkeit (WCAG AA) bei Profil-Initialen, Schlummer-Tasten und Statushinweisen, Unterstützung für reduzierte Bewegung, größere Tippflächen, VoiceOver-Sortierung unter iOS, „Kein Profil“-Auswahl sowie Sicherheitsabfragen vor dem Verlassen oder Abmelden.

## 2.3.4 – 2026-12-09
🔧 Stabilität & Zuverlässigkeit:
• Verständliche Hinweise & reibungslose Tageswechsel: Fehlende Zugriffsrechte oder Statusänderungen beim Aufwachen werden nun mit klaren Hinweisen statt „Unbekannt“ angezeigt, und automatische Tageswechsel greifen zuverlässiger ohne störende Fehlermeldungen.
• Zuverlässigere Zeitpläne: Gespeicherte Weckzeiten werden einheitlich im kurzen Stunden-Minuten-Format abgelegt, sodass bestehende und neue Familienprofile jederzeit problemlos aktualisiert werden können.

## 2.3.3 – 2026-12-08
🔧 Stabilität & Zuverlässigkeit:
• Verlässliche Zeitplan-Benachrichtigungen: Automatische Tagesaktualisierungen blockieren keine direkt folgenden manuellen Änderungen mehr, sodass Familienmitglieder wieder zuverlässig informiert werden.
• Saubere Build-Konfiguration: Korrigierte Übernahme der Konfiguration für die optionale, anonyme Nutzungsanalyse in Release-Builds.

## 2.3.2 – 2026-12-04
🔒 Sicherheit & Wartung:
• iOS Lock-Screen-Schutz: Das Kurzbefehl-/Kontrollzentrum-Intent zum Umschalten des globalen Weckers (`ToggleGlobalAlarmIntent`) erfordert nun eine Geräte-Authentifizierung.
• Backend-Härtung: Zeitstempel-Validierung für `pushMeta`-Einträge, korrigierte Lock-Reihenfolge bei Schedule-Benachrichtigungen sowie konsistentes IP-Rate-Limiting (inkl. Fallback-Bucket) beim Passwort-Reset.
• CI-Workflow-Hygiene: Vollständiges Commit-SHA-Pinning in `baseline-profile.yml` und isoliertes Python-`venv` für die hash-gepinnte Metadaten-Generierung in den Release-Pipelines.

## 2.3.1 – 2026-11-19
✨ Neu & Verbessert:
• Vereinheitlichte Weckzeit- & Schlummer-Logik: Die Alarm-Planung unter Android sowie die Schlummer-Verwaltung unter iOS wurden weiter zentralisiert, sodass Zeitpläne, Übergangsfristen und Schlummer-Limits konsistenter greifen.
• Zuverlässigere Fehlerbehandlung & Synchronisation: Einheitliche Fehlerzuordnung und sauber gekapselte Cloud-Schnittstellen auf Android und iOS verbessern die Stabilität bei Verbindungs- und Synchronisationsproblemen.
• Gestärkte Backend- & Release-Sicherheit: Verschärfte Zugriffs- und Ratenprüfungen im Backend sowie hash-verifizierte Build-Abhängigkeiten in den Release-Workflows.

## 2.3.0 – 2026-11-16
✨ Neu & Verbessert:
• Zuverlässigere Zeitzonen & Tageswechsel: Familiengruppen speichern ihre Zeitzone direkt bei der Erstellung, sodass automatische Tagesresets und Zeitpläne weltweit präziser greifen.
• Verlässliche Urlaubsplanung: Wecker für den ersten Tag nach dem Urlaub werden vorausschauend berechnet und rechtzeitig vorbereitet; Schlummer- und Erinnerungsdaten nutzen einheitliche gregorianische Kalendergrenzen.
• Stabilere Offline- & Cloud-Synchronisation: Offline angelegte Familiengruppen werden beim nächsten Online-App-Start automatisch synchronisiert, Statusänderungen aktualisieren Zeitstempel lückenlos und aktive Familien bleiben zuverlässig vor Inaktivitätsbereinigung geschützt.
• Reibungslose Familienverwaltung: Verbesserte Ersteller-Übergabe beim Verlassen einer Familie, präzisere Löschprüfungen sowie saubereres Verhalten beim Pausieren über Schnellaktionen und Neustarts.
• Barrierefreiheit & Lokalisierung: Vollständig lokalisierte Zugänglichkeitshinweise im Morgenplan, ergänzte Sprachlinks für Rechtstexte sowie erweiterte Build- und Sicherheits-Hygiene.
• Schnellerer App-Start: Vorkompilierte Startup-Profile beschleunigen den Kaltstart der Hauptansicht und der Wecker-Anzeige unmittelbar nach App-Updates.

## 2.2.12 – 2026-11-14
✨ Neu & Verbessert:
• Feedback & Bewertungen: Sanfte Einladung zur App-Bewertung nach den ersten genutzten Tagen außerhalb der morgendlichen Weckzeit.
• Verständlichere Store-Texte: Lokalisierte App-Titel und präzisere Beschreibungen in allen unterstützten Sprachen.

## 2.2.11 – 2026-11-13
✨ Neu & Verbessert:
• Zuverlässigere Wecker & Datensicherung: Gespeicherte Zeitpläne, Wecktöne und Pufferzeiten greifen nach einem Geräteneustart noch stabiler ineinander.
• Stärkere Cloud-Sicherheit: Familienprofile und Backend-Anfragen werden strenger geprüft und besser gegen unbefugte Änderungen abgesichert.
• Saubere Standardkonfiguration: Telemetrie- und E-Mail-Einstellungen sind konsequent vom öffentlichen Quellcode getrennt, sodass lokale Builds und Forks keine ungewollten Daten senden.
• Vollständige Übersetzungen: Fehlende Texte zu Schichtplänen, Pausen- und Weckfunktionen wurden in allen unterstützten Sprachen ergänzt.

## 2.2.10 – 2026-11-12
✨ Neu & Verbessert:
• Höchste Weckzeit-Präzision: Plattformübergreifende Harmonisierung von Weckzeitberechnung, Tageswechseln und Schlummer-Absorption zwischen Android und iOS anhand einheitlicher Testvektoren.
• Maximale Datensicherheit: Verfeinerte Cloud-Sicherheitsregeln schützen Familienkonfigurationen zuverlässig vor unberechtigten Änderungen und validieren Eingaben lückenlos.
• Transparente Lizenzierung: Open-Source-Dokumentation mit offiziellen Store- und SDK-Zusatzrechten nach GPLv3 §7 aktualisiert.

## 2.2.9 – 2026-11-03
✨ Neu & Verbessert:
• Höchste Weckzeit-Präzision: Vereinheitlichte Berechnungslogik für Weckzeiten und verlässliche Wecker-Planung bei geänderten Berechtigungen.
• Schutz lokaler Daten: Sicherer lokaler Speicher schützt deine Familienprofile auch bei Versions-Updates zuverlässig vor Datenverlust.
• Verbesserte Synchronisation: Verhindert doppelte Familienerstellung bei Verbindungswechseln und sichert Kontolöschungen lückenlos ab.
• Zuverlässige Schlummerfunktion: Präzise Schlummer-Tagesgrenzen verhindern vorzeitiges Zurücksetzen und stellen Wecker auch nach App-Neustarts pünktlich nach.
• Optimierte Stabilität & Lokalisierung: Schlankere Einstellungen, vollständige Übersetzungen für Schnellaktionen und verbesserte Datumsformate weltweit.

## 2.2.8 – 2026-10-30
✨ Neu & Verbessert:
• Höchste Wecker-Zuverlässigkeit nach Neustarts: Wecker werden auch nach nächtlichen Geräteneustarts ohne vorheriges Entsperren pünktlich ausgelöst.
• Präziser Wecktermin: Nachholalarme nach kurzen Systemunterbrechungen überschreiben nicht mehr die dauerhaft hinterlegte Weckzeit.
• Robuste Schlummerfunktion: Der Zähler für wiederholtes Schlummern wird beim Neustart verlässlich weitergeführt und nicht mehr zurückgesetzt.
• Störungsfreies Abmelden: Benachrichtigungs-Token werden bei der Abmeldung sofort sauber aus der Cloud deregistriert, um verwaiste Mitteilungen auszuschließen.
• Verbesserte Stabilität: Optimierte Absicherung externer Informationslinks und lückenlose Aktualisierung der lokalen Datensicherung beim Entfernen von Profilen.

## 2.2.7 – 2026-10-26
✨ Neu & Verbessert:
• Präziser Zeitplan: Zuverlässige Puffer-Berechnung im gemeinsamen Morgenplan, auch wenn Familienmitglieder ohne Badezimmerbedarf eingeplant sind.
• Sichere Abmeldung: Vollständige Bereinigung lokaler Daten und zuverlässiges Deaktivieren aktiver Wecker beim Abmelden oder Kontolöschen.
• Höchste Wecker-Zuverlässigkeit: Optimierte Schlummerfunktion, verlässliche Alarme bei Zeitzonenwechseln und lückenlose Folge-Planung bei verpassten Weckern.

## 2.2.5 – 2026-10-22
✨ Verbessert:
• Verlässliche Folge-Wecker: Nach „Schon wach“ oder dem Beenden des Weckers wird sofort der nächste Tag geplant, während der heutige Badplan bestehen bleibt.
• Individuelle Frühstücksdauer: Eigene Frühstückszeiten bleiben bei jeder Planänderung dauerhaft erhalten.
• Präziser Morgenplan: Genauere Konflikterkennung bei festen Wunsch-Weckzeiten und verlässlicher Tageswechsel.
• Sprachqualität: Vervollständigte Übersetzungen in allen Sprachen.

## 2.2.4 – 2026-10-10
✨ Verbessert:
• Zuverlässige Zeitplanung: Eindeutigere Hinweise bei Terminkonflikten im Morgenplan für noch mehr Klarheit.
• Reibungslose Einladung: Erkannte Einladungscodes aus der Zwischenablage werden jetzt weltweit in jeder Sprache fehlerfrei angezeigt.
• Höchste Stabilität: Verbesserte Wecker-Abschaltung und optimierte Hintergrundprozesse sorgen für einen rundum verlässlichen Start in den Tag.

## 2.2.3 – 2026-10-09
✨ Verbessert:
• Flexible Frühaufsteher: Der gemeinsame Morgenplan passt sich jetzt auch an sehr frühe Startzeiten vor 4:00 Uhr morgens verlässlich an.
• Reibungslose Bedienung: Fenster und Einstellungen lassen sich noch intuitiver und bequemer schließen.
• Verlässliche Abläufe: Verbesserte Zeitsynchronisation und stabilere Hintergrundprozesse für die ganze Familie.
• Ressourcenschonend: Optimierter Speicher- und Energieverbrauch bei Hinweisen und Hilfetexten.

## 2.2.2 – 2026-10-09
✨ Verbessert:
• Pünktliche Abend-Erinnerung: Die tägliche Erinnerung am Vorabend erreicht dich jetzt minutengenau zur gewohnten Zeit.
• Verlässliche Synchronisation: Große Familienprofile und Aktualisierungen der Morgenroutine werden noch stabiler im Hintergrund abgeglichen.
• Reibungslose Abläufe: Optimierte Datenbereinigung und verbesserte Hintergrundstabilität sorgen für ein rundum verlässliches Erlebnis.

## 2.2.1 – 2026-10-08
✨ Verbessert:
• Nahtloser Familienbeitritt: Einladungscodes aus der Zwischenablage werden beim Öffnen des Beitreten-Bildschirms automatisch erkannt und vorausgefüllt.
• Schnelles Einfügen: Neuer Einfügen-Knopf direkt im Code-Feld zum blitzschnellen Übernehmen von Einladungen.
• Klares Feedback: Eine dezent eingeblendete Bestätigung zeigt dir sofort, dass dein Einladungscode erkannt wurde.

## 2.2.0 – 2026-10-08
✨ Verbessert:
• Flexible Weckzeiten: Wenn du für denselben Tag einen späteren Wecker einstellst, ist er sofort verlässlich aktiv und die Taste „Schon wach?“ steht wie gewohnt bereit.

## 2.1.24 – 2026-10-07
✨ Verbessert:
• Bessere Lesbarkeit: Texte in der Einführung passen sich jetzt flexibel an jeden Bildschirm an, ohne dass Bedienelemente den Text überdecken.
• Perfekt lokalisiert: Datums- und Wochentagsanzeigen im Zeitplan passen sich nun weltweit der gewohnten Landesschreibweise an.
• Klarere Rückmeldungen: Sobald du dein erstes Profil anlegst, erhältst du eine kurze Bestätigung über deine aktiven Weckzeiten.
• Sichere Hinweise: Verbindungsmeldungen lassen sich jetzt bequem per Knopfdruck schließen, ohne versehentlich die Familie zu verlassen.
• Aufgeräumter Zeitplan: Profile ohne Badezimmerzeit zeigen keine redundanten Zeitspannen mehr an.
• Kompaktere Kopfzeile: Der obere Bildschirmbereich ist nun eleganter und übersichtlicher gestaltet.
• Bequemere Bedienung: Die Pufferzeit für das Badezimmer lässt sich noch einfacher anpassen, ohne von anderen Tasten verdeckt zu werden.

## 2.1.23 – 2026-10-05
✨ Verbessert:
• Zuverlässige Synchronisation: Aktualisierungen innerhalb der Familie und Statusanzeigen synchronisieren jetzt noch stabiler und ohne Verzögerung.
• Verständliche Hinweise: Bei fehlender Internetverbindung erhältst du ab sofort eine klare Rückmeldung.
• Reibungsloser Familienwechsel: Der Wechsel oder Beitritt zu einer neuen Familiengruppe läuft sauber und unterbrechungsfrei.

## 2.1.22 – 2026-10-01
✨ Verbessert:
• Nahtloses Update: Deine Familie und alle Einstellungen bleiben beim Aktualisieren sofort aktiv erhalten, ohne erneute Einführungstour.
• Zuverlässige Weckzeiten: Bestehende Wecker starten nach einem Update automatisch wieder wie gewohnt.

## 2.1.21 – 2026-10-01
✨ Verbessert:
• Zuverlässige Weckzeiten: Alle Wecker für die ganze Familie bleiben auch nach einem Geräteneustart sicher aktiv.
• Klingelt garantiert: Der Weckton ertönt jetzt in jeder Situation verlässlich in voller Lautstärke.
• Einfachere Bedienung: Die Reihenfolge eurer Morgenroutine lässt sich noch leichter und barrierefrei anpassen.
• Spürbar flüssiger: Einstellungen und Änderungen speichern und laden ohne Verzögerung.

## 2.1.20 – 2026-09-25
✨ Verbessert:
• Zuverlässige Morgenroutinen: Verbesserte Stabilität und reibungslose Weck- und Schlummerabläufe für die ganze Familie.
• Nahtlose Synchronisation: Aktualisierungen von Weckzeiten und Statusmeldungen werden noch verlässlicher geteilt.
• Klarere Hinweise: Verständliche Rückmeldungen bei Verbindungsproblemen oder Anpassungen im Familienplan.

## 2.1.19 – 2026-09-20
✨ Neu & Verbessert:
• Sofortige Synchronisation: Änderungen an Weckzeiten, Wochenplänen und der Reihenfolge werden ab sofort ohne Verzögerung für die gesamte Familie aktualisiert.
• Wach-Status in Echtzeit: Sobald du deinen Wecker morgens ausschaltest, sehen alle anderen Familienmitglieder sofort, wer bereits aufgestanden ist.
• Präziserer Tages-Reset: Der nächtliche Neustart der Weckzeiten passt sich jetzt noch genauer an die individuellen Pläne jedes Familienmitglieds an.
• Verbesserte Zuverlässigkeit: Zahlreiche Optimierungen unter der Haube sorgen für noch stabilere Weckabläufe und sauberere Benachrichtigungen.

## 2.1.18 – 2026-09-19
✨ Verbessert:
• Zuverlässige Weckzeiten: Die automatische Zeitberechnung für späte Schichten und frühe Morgenstunden läuft jetzt noch präziser.
• Pünktlicher Tageswechsel: Der tägliche Wecker- und Schlummer-Reset stellt sich am nächsten Morgen verlässlich und pünktlich für die ganze Familie zurück.

## 2.1.17 – 2026-09-14
✨ Verbessert:
• Schnellerer Start: Die Einführung ist auf 3 kurze Schritte gestrafft. Mit „Überspringen“ bist du sofort startklar.
• Entspannter Einstieg: Keine störenden Abfragen beim ersten Öffnen – Mitteilungen für Wecker und Erinnerungen aktivierst du bequem mit einem Klick.
• Direkter Login: Bestehende Konten können sich sofort auf der Startseite anmelden.
• Feinschliff: Klarere Hinweise und Bestätigungen in allen Menüs.

## 2.1.16 – 2026-09-10
✨ Verbessert:
• Urlaubsmodus stabil beenden: Das vorzeitige Beenden des Urlaubsmodus funktioniert jetzt reibungslos ohne Abstürze.
• Aufgeräumter Startbildschirm: Bei aktivem Urlaub wird eine einheitliche, kompakte Übersichtskarte angezeigt – ganz ohne doppelte Anzeigen.
• Neue Urlaubs-Schnellauswahl: Urlaubsdauer bequem im übersichtlichen Raster wählen (7 Tage, 14 Tage, bis Monatsende oder Wunschdatum).

## 2.1.15 – 2026-09-10
✨ Verbessert:
• Urlaubsmodus mit Verschlaf-Schutz: Wecker pausieren in den Ferien und schalten sich am ersten Schultag oder Arbeitstag danach automatisch wieder pünktlich ein.
• Klare Vorschau & Presets: Die 2-Zeilen-Anzeige zeigt den letzten Ferientag und den ersten Wecktermin. Urlaub lässt sich per Klick wählen (+1 oder +2 Wochen).
• Morgen-Ablauf optimiert: „Bad ist frei!“ erscheint passgenau erst nach dem Aufstehen und bleibt auch nach dem Alarm verlässlich erreichbar.

## 2.1.14 – 2026-09-10
✨ Verbessert:
• Dauerhafte Weckzeiten: Neu angelegte Profile und Weckzeiten bleiben ab sofort auch nach dem Schließen und erneuten Öffnen der App immer zuverlässig erhalten.
• Sofort startklar: Deine Familienmitglieder und Weckzeiten stehen beim App-Start direkt ohne Verzögerung bereit.

## 2.1.13 – 2026-09-10
✨ Verbessert:
• Felsenfest geschützt: Deine Familie, Weckzeiten und Profile bleiben auch ohne Internetverbindung oder bei schlechtem Empfang jederzeit zuverlässig erhalten.
• Frühstückszeiten sicher: Einstellungsänderungen am Weckplan behalten deine individuellen Frühstückszeiten dauerhaft bei.
• Klare Texte: Fehlerhafte Übersetzungen wurden korrigiert für eine verständliche App in allen Sprachen.

## 2.1.12 – 2026-09-09
✨ Verbessert:
• Zuverlässige Anmeldung: Dein Profil und deine Familie bleiben auch nach dem Ab- und Wiederanmelden jederzeit sicher erhalten.
• Sofort startklar: Deine Weckzeiten und Familienmitglieder sind beim Öffnen der App direkt ohne Verzögerung sichtbar.
• Nahtlose Synchronisation: Weckzeiten und Urlaubszeiten werden jederzeit zuverlässig und aktuell zwischen deinen Geräten abgeglichen.

## 2.1.11 – 2026-09-06
✨ Neu:
• „Bad ist frei!“-Signal: Mit einem Klick der nächsten Person Bescheid geben, sobald das Badezimmer frei ist.
• Eigene Frühstückszeit: Die Dauer fürs Frühstück lässt sich jetzt für jedes Familienmitglied passgenau einstellen.
• Urlaubsmodus: Wecker für die Ferienzeit einfach pausieren – die abendliche Erinnerung meldet sich erst rechtzeitig vor dem ersten Schultag wieder.

## 2.1.10 – 2026-09-03
✨ Verbessert:
• Bessere Verständlichkeit: Technische Fehlermeldungen bei Verbindungsproblemen wurden durch klare, verständliche Hinweise ersetzt.
• Barrierefreiheit & Komfort: Vollständige Screenreader-Unterstützung für alle Bedienelemente in allen unterstützten Sprachen sowie ein bequemer Schließen-Button in allen Menüs und Dialogen.
• Optimierte Telemetrie & Stabilität: Verbesserte Hintergrundprozesse sorgen für einen noch flüssigeren Ablauf und schonen den Akku.

## 2.1.9 – 2026-09-01
✨ Neu & Verbessert:
• Abendliche Wecker-Erinnerung: Ein dezenter Hinweis um 20:30 Uhr erinnert dich abends daran, deinen Weckplan für den nächsten Morgen kurz zu prüfen – damit niemand verschläft.
• Volle Flexibilität: Die abendliche Erinnerung lässt sich in den Profileinstellungen jederzeit ganz einfach mit einem Klick aktivieren oder deaktivieren.
• Datenschutz & Stabilität: Optimierte Hintergrund- und Telemetrieprozesse sorgen für noch höhere Zuverlässigkeit und schonen den Akku.

## 2.1.8 – 2026-09-01
✨ Verbessert:
• Verbesserter Datenschutz & Stabilität: Eine noch sparsamere und ressourcenschonende Messung im Hintergrund sorgt für höchste Zuverlässigkeit und noch bessere Stabilität im Alltag – vollkommen anonym und ohne persönliche Daten.
• Zuverlässigere Abläufe: Optimierte Hintergrundprozesse sorgen für einen noch flüssigeren Ablauf und schonen den Akku.

## 2.1.7 – 2026-08-31
✨ Verbessert:
• Verbesserter Datenschutz & Stabilität: Eine noch sparsamere und ressourcenschonende Messung im Hintergrund sorgt für höchste Zuverlässigkeit und noch bessere Stabilität im Alltag – vollkommen anonym und ohne persönliche Daten.
• Zuverlässigere Abläufe: Optimierte Hintergrundprozesse sorgen für einen noch flüssigeren Ablauf und schonen den Akku.

## 2.1.6 – 2026-08-31
✨ Neu & Verbessert:
• Sanftes Aufwachen: Dein Wecker startet jetzt leise und wird über 30 Sekunden behutsam lauter – für einen stressfreien Start in den Tag, besonders für Kinder.
• Volle Kontrolle: Die ansteigende Lautstärke lässt sich in den Einstellungen jederzeit ganz nach deinen Wünschen an- oder ausschalten.

## 2.1.5 – 2026-08-26
✨ Verbessert:
• Pünktlich bei Zeitumstellung: Automatische Absicherung bei Sommer- und Winterzeit, damit dein Wecker verlässlich zur gewohnten Zeit klingelt.
• Praktischer Schnellzugriff: Schalte deinen Wecker jetzt noch bequemer direkt über das Schnellmenü deines Smartphones ein und aus.
• Feinschliff für die App-Tour: Perfekt angepasste Texte und saubere Übergänge bei der Einführung und in den Einstellungen.

## 2.1.4 – 2026-08-24
✨ Verbessert:
• Kompakterer Kopfbereich: Eine schlankere Ansicht oben sorgt für mehr Übersicht und besseren Fokus auf deinen Familien-Weckplan.
• Zuverlässige Sprachauswahl: Der Wechsel der Sprache wird nun direkt und fehlerfrei in der gesamten App übernommen.
• Aufgeräumte Einstellungen: Das Einstellungsmenü und der Fußbereich wurden übersichtlicher gestaltet.

## 2.1.3 – 2026-08-24
✨ Verbessert:
• Flexibler früher wach: Der Button „Ich bin schon wach“ erscheint jetzt passgenau 4 Stunden vor deinem nächsten Wecker – ideal, um das Klingeln vorab sanft zu deaktivieren.
• Verbesserte Zuverlässigkeit: Optimierungen im Hintergrund sorgen für noch stabilere Weckabläufe.

## 2.1.2 – 2026-08-23
✨ Verbessert:
• Direkt am richtigen Tag: Beim Bearbeiten eines Familienmitglieds öffnet sich automatisch der aktuell ausgewählte Wochentag.
• Spürbares Feedback: Dezente Vibration bei wichtigen Aktionen wie Wecker ein-/ausschalten, „Schon wach“ und Pufferzeiten anpassen.
• Ruhigere Ansicht: Die Symbole in der oberen Leiste bleiben jederzeit stabil am selben Platz.
• Flüssigere Bedienung: Schnellere Reaktionszeiten im Einstellungsmenü.

## 2.1.1 – 2026-08-08
✨ Verbessert:
• Bessere Übersetzungen: Fehler behoben, bei denen in einigen Sprachen Platzhalter-Texte bei der Badezeit ("minutes_suffix") oder den Tönen ("sound_name_standard") angezeigt wurden. Der eigene Namens-Badge ("Du") ist nun in allen Sprachen korrekt übersetzt.
• Stabile Profilfarben: Die Hintergrundfarben der Initialen-Kreise in der Mitgliederliste bleiben jetzt dauerhaft stabil und ändern sich nicht mehr nach einem Neustart der App.
• Zuverlässiges Teilen: Der Einladungstext zum Teilen eures Familiencodes wird nun wieder in allen Fällen zuverlässig ausgegeben.

## 2.1.0 – 2026-08-06
✨ Verbessert:
• Zuverlässigeres Wecken: Fehler behoben, bei denen Wecker zur falschen Zeit oder doppelt klingelten.
• Einfacheres Einladen: Der Freigabelink zum Beitreten einer Familie funktioniert jetzt noch flüssiger und der Einladungstext wird wieder zuverlässig angezeigt.

## 2.0.7 – 2026-07-24
✨ Verbessert:
• Zuverlässigeres Aufwachen: Ein Problem wurde behoben, bei dem die Schlummerfunktion fälschlicherweise die „Schon wach“-Option überschrieben hat.

## 2.0.6 – 2026-07-22
✨ Verbessert:
• Zukunftssicher: Wir haben die App unter der Haube aktualisiert, um die neuesten Richtlinien der App-Stores zu erfüllen und maximale Stabilität zu gewährleisten.
• Aufgeräumter Code: Ein ungenutzter Lottie-Platzhalter wurde entfernt für eine sauberere Codebasis.

## 2.0.5 – 2026-07-20
✨ Verbessert:
• Schnellerer App-Start & weniger Speicherplatz: Wir haben das Design und die Ladezeiten optimiert, damit die App noch flüssiger läuft und weniger Speicherplatz auf deinem Gerät belegt.
• Besseres Weck-Erlebnis: Die Anzeige des klingelnden Weckers passt sich nun noch nahtloser an moderne Bildschirme an.
• Zuverlässige Links: Die Links im Einstellungsmenü lassen sich wieder fehlerfrei öffnen.

## 2.0.4 – 2026-07-16
✨ Verbessert:
• Einstellungen-Button bleibt jetzt ruhig stehen, auch wenn im Hintergrund synchronisiert wird.
• Allgemeine Stabilitäts- und Performance-Verbesserungen unter der Haube.

## 2.0.3 – 2026-07-14
✨ Verbessert:
• Lesbarkeit optimiert: Der Text in der kurzen App-Tour wird auf kleineren Bildschirmen nicht mehr abgeschnitten.
• Erhöhte Sicherheit bei der Übermittlung von Feedback-Nachrichten.

## 2.0.2 – 2026-07-12
✨ Verbessert:
• Navigation stabiler – kein Absturz mehr beim schnellen Wechsel zwischen Einstellungen und Hauptbildschirm
• Einheitlichere Schließen-Buttons in allen Dialogen und Overlays
• Zurück-Button-Text wird nicht mehr abgeschnitten
• Schnellerer und robusterer Backend-Betrieb durch interne Optimierung

## 2.0.1 – 2026-06-24
🆕 Offline-Modus – Familien erstellen und Mitglieder verwalten funktioniert jetzt auch ohne Internet. Automatische Synchronisierung sobald die Verbindung zurückkehrt.

✨ Verbessert:
• Wecker-Einrichtung komplett ohne Netzwerk möglich
• Daten überleben App-Neustart auch offline (iOS + Android)
• Schnellerer App-Start durch lokalen Cache
• Familie verlassen funktioniert jetzt auch wenn die Familie nicht mehr existiert

## 2.0.0 – 2026-06-18
🆕 Familien-Snooze-Sync – Snoozt jemand, passt sich der Plan automatisch an. Snooze-Zähler und 💤-Symbol zeigen den Status live.

✨ Verbessert:
• Snooze auf dem Sperrbildschirm wieder zuverlässig
• Snooze-Zähler zeigt korrekt 1/2, 2/2 (statt immer 1/2)
• Initialen-Avatare in der Mitglieder-Liste
• Barrierefreiheit: Labels für alle Bedienelemente
• Nachtschicht-Zeiten korrekt erkannt
• Kein Geisterwecker mehr – auch nicht beim Pausieren
• Snooze-Status überlebt Geräte-Neustart

## 1.9.17 – 2026-06-03
• Snooze klingelt wieder zuverlässig, Telefon bleibt gesperrt
• Flüssigeres Scrollen im Weckplan
• Kein versehentliches Entsperren nach Stopp/Snooze
• Verbesserte Barrierefreiheit für Screenreader

## 1.9.16 – 2026-06-03
• Snooze komplett überarbeitet – klingelt zuverlässig nach 5 Min
• Wecker-Stopp öffnet direkt die App
• Keine doppelten/überlappenden Wecktöne mehr
• Stabiler Offline-Modus mit sicherem Rollback

## 1.9.15 – 2026-06-01
• Neue Mitglieder haben Wecker standardmäßig aus (Opt-In pro Tag)

## 1.9.14 – 2026-05-29
• Inaktive Buttons besser lesbar in Hell/Dunkel
• Verständliche Hinweise wenn Käufe nicht möglich sind

## 1.9.13 – 2026-05-28
• Hilfetexte und Tipps wiederhergestellt
• Einheitlicheres Design (Buttons, Eingabefelder, Kontraste)
• Markenkonformer Google-Login-Button
• Weck-Screen passt sich an Notch an
• Registrierungs-Fehler behoben

## 1.9.12 – 2026-05-26
• Bad-Puffer korrekt für nachfolgende Mitglieder berechnet
• Manuelle 0-Min-Overrides überschreiben globalen Puffer zuverlässig
• Kursive Anzeige bei vererbtem Puffer-Wert

## 1.9.11 – 2026-05-26
• Konto-Löschung entfernt alle Daten vollständig
• Inaktive Test-Accounts werden nach 30 Tagen aufgeräumt
• Übersichtlichere Ansicht mit weniger Tooltips

## 1.9.10 – 2026-05-25
• Bestätigung bei Reihenfolge-Änderungen (nur heute / ganze Woche)
• „Schon wach"-Button bleibt am Weckertag dauerhaft sichtbar
• Push nur bei manuellen Änderungen, keine Auto-Reset-Benachrichtigungen

## 1.9.9 – 2026-05-23
• AutoFix korrigiert nur den gewählten Wochentag
• Seltener App-Start-Fehler behoben
• Weckplan-Details bei unlösbaren Konflikten ausgeblendet

## 1.9.8 – 2026-05-22
• Wochentagspläne: Reihenfolge und Zeiten pro Tag individuell anpassbar
• Neuer Empty State für Tage ohne Wecker

## 1.9.7 – 2026-05-22
• Stabilitätsverbesserungen beim App-Start
• Review-Anfragen zu passenderen Zeitpunkten
• Besseres Theme-Verhalten und lesbarere Fehlerkacheln

## 1.9.6 – 2026-05-21
• Puffer-Tooltip erklärt die Funktion
• Kein Absturz mehr beim Start über Wecker-Mitteilung
• Modernere Einstellungsspeicherung
• Farbliche Anpassungen an das Schlaf-Theme

## 1.9.5 – 2026-05-20
• Einfacher Modus für Mitglieder ohne feste Badezimmer-Reihenfolge
• Voller Funktionsumfang auf allen Plattformen
• Automatische Profil-Wiederherstellung nach Neuinstallation

## 1.9.4 – 2026-05-16
• Puffer nach dem Bad (global oder individuell)
• Familie per Share-Button einladen
• Automatisches 12h/24h-Format
• Kompaktere Mitglieder-Karten mit Icons

## 1.9.3 – 2026-05-15
• Material Icons statt Emojis im gesamten Weckplan
• Icons in Einstellungen und Mitglieder-Editor

## 1.9.2 – 2026-05-13
• Vollständigere Übersetzungen in allen Sprachen
• Performance-Optimierungen

## 1.9.1 – 2026-05-10
• Kürzeres Onboarding
• Neuer „Hinzufügen"-Button unten rechts
• Besserer Kontrast auf Familien-Karten
• „Wach"-Button erscheint erst 2h vor dem Wecker

## 1.9.0 – 2026-05-06
🆕 Ohne Account loslegen – Familie gründen oder beitreten ohne Registrierung.
7 neue Sprachen (22 insgesamt).

• Profil wird nach Neuinstallation sofort erkannt
• Smarter AutoFix bei Zeitkonflikten
• Überarbeitetes Onboarding mit Maskottchen
• Verifizierungs-Mails öffnen die App direkt
• Diverse Bugfixes (Doppel-Wecker, Sprachauswahl, Sync)

## 1.8.0 – 2026-04-21
🆕 Push-Benachrichtigungen bei Planänderungen. Push-Toggle in Einstellungen. Familien-Events. Smartes Review-System. 20 Weck-Sprüche.

• Live-Sync auf allen Geräten
• Zuverlässigerer Wecker auf dem Sperrbildschirm
• Tastatur-Dialog statt Uhrzeiger bei Zeitauswahl
• Stabilitäts- und Design-Verbesserungen

## 1.7.0 – 2026-04-06
🆕 Berechtigungs-Warnung. Auto-Profilverknüpfung. Wochentags-Planung.
• Diverse Bugfixes (Wecker nach Aus/Ein, „Wach"-Button, Sync)

## 1.6.0 – 2026-03-23
• Verbessertes Einladungslink-Feedback
• Korrekte Zeitberechnung um Mitternacht

## 1.5.0 – 2026-03-21
🆕 Onboarding-Tour mit Panda. Neues App-Icon. Feedback-Funktion.

## 1.4.0 – 2026-03-19
🆕 Onboarding-Tour (5 Screens). Bessere Passwort-Manager-Kompatibilität.

## 1.3.0 – 2026-03-17
🆕 In-App-Bewertung. Bessere Darstellung inaktiver Tage.

## 1.2.0 – 2026-03-17
🆕 Feedback-Screen. Wochentag-Konfiguration. Bugfixes.

## 1.1.0 – 2026-03-15
🆕 Snooze (5 Min) mit Banner und Abbruch. Wecker nach Neustart zuverlässig.

## 1.0.0 – 2026-03-12
🎉 Erster Release – Familien-Wecker mit Badezimmer-Planung und Einladungscodes.
