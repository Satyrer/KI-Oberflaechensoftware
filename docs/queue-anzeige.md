# Queue-Anzeige

Die gemeinsame Ansicht befindet sich im Haupttab **Queue**. Die Statuszeile
am unteren Fensterrand bleibt auch in Chat, Story, Medien und Agent sichtbar.

- **Diese Anwendung** zeigt Auftraege dieser Sitzung: Chatantworten, Chatimport,
  Story-Kontextaufbau und Fortsetzung, Medienkonvertierung und Transkription.
  Im verbundenen Agentenprojekt werden Warteliste und Auftragsstatus nach Job-ID
  zusammengefuehrt. Fuer Dateien eines Transkriptionsstapels gibt es einzelne Eintraege.
- **Server-Queue** liest die gemeldeten Serverquellen, auch wenn die Auftraege
  ausserhalb dieser Anwendung gestartet wurden. Eine Serie und ihre Unterauftraege
  werden dargestellt; die Zusammenfassung zaehlt nur die untersten Auftraege.
  Lokale Auftraege und Server-Teilschritte werden nicht addiert.

Beendete Auftraege verlassen die aktive Anzeige automatisch. Das gilt auch fuer
Fehlschlaege und fuer Serverauftraege, deren Bearbeitung beendet ist und deren
Ergebnis noch fachlich zu pruefen ist (`awaiting_review`). **Verlauf anzeigen**
holt diese Eintraege zurueck; beide Tabs haben einen eigenen Schalter. Die
Zusammenfassung trennt laufende/wartende Arbeit vom beendeten Verlauf. Ein
Wiederanlaufbedarf (`recovery_required`), ein unklarer Zustand oder ein veralteter
offener Auftrag bleibt dagegen sichtbar. Lokale offene Pruefungen bleiben
ebenfalls sichtbar. Keine Ergebnisdatei und kein Serverauftrag wird geloescht.

Statusfarben kennzeichnen laufende, wartende, zu pruefende, fehlgeschlagene und
abgeschlossene Aufgaben. Fortschrittsbalken erscheinen nur bei gemeldeten
Zaehlerwerten. Bei Bildserien sind dies versuchte Merkmalsgruppen, einschliesslich
Fehlern; die Fehlerzahl steht separat dabei. Ein beendeter Modelllauf ist keine
fachliche Freigabe. Queuepositionen gelten nur innerhalb des jeweiligen queueScope.

Die Anzeige loest keine Modellaufrufe aus und veraendert weder Reihenfolge noch
KI-Payloads. Pause, Abbruch und Freigabe bleiben bei der jeweiligen Verwaltung.
**Verlauf leeren** entfernt nur abgeschlossene lokale Anzeigeeintraege.
Der lokale Verlauf gilt fuer die aktuelle Anwendungssitzung; hoechstens 200
abgeschlossene Eintraege werden gehalten.

## Serverquellen

Alle fuenf Sekunden werden Dateien namens `monitor-snapshot.json` im Statusordner
und in dessen direkten Unterordnern gelesen. Standard:
`C:/KI Arbeitsbereich/Eigene AI/Shared`.
**Statusordner waehlen** aendert die Quelle fuer diese Sitzung. Fuer einen festen
anderen Standard kann Java mit `-Dki.queueMonitorDirectory=...` gestartet werden.

Der Vertrag ist `schreibai.work-monitor.v1`: `generatedAt`, `source`
(`id`, `scope`, `readOnly=true`) und `records`. Datensaetze enthalten stabile IDs,
optional `parentId`, Bereich, Titel, Status, Phase, Zeitstempel und optionalen
Fortschritt (`completed`, `total`, `unit`) sowie `queuePosition` und `queueScope`.
Die GUI liest maximal 64 Dateien mit je 2 MiB und 5000 Datensaetzen. Der Producer
soll den Snapshot atomar ersetzen; Tokens, Prompts, Bilder und Rohantworten
gehoeren nicht in diese Dateien.

Ohne Snapshot wird **kein Serverstand** angezeigt, nicht eine leere Queue.
Unlesbare oder verschwundene Quellen behalten ihren letzten Stand mit einer
Warnung. Offene Auftraege ohne Meldung seit 120 Sekunden gelten als veraltet.
Abgeschlossene Quellen benoetigen keinen dauernden Heartbeat.
Die Anzeige umfasst nur tatsaechlich angeschlossene Quellen. Noch nicht
angebundene Worker werden nicht als vollstaendig erfasst dargestellt.

## Agentenlaeufe seit 30. Oktober 2026

Die Quelle `coding-agent-jobs` zeigt alle offenen Agentenjobs sowie die letzten
200 beendeten Jobs, auch ausserhalb der Oberflaeche gestartete Serienlaeufe.
Jeder Lauf hat eine stabile Job-ID und eine eigene Zeile. OMP1, OMP2/Minitest
und OMP3/Zwischentest sind erkennbar benannt. Die Anzeige benoetigt keine
Verbindung zu einem einzelnen Agentenprojekt im Agent-Tab.

Die Details nennen Modellauswahl, Bearbeitungsphase, abgerechnete/gestartete
Modellaufrufe, Fehlerkennung und die letzte Auftragsmeldung. Aufrufzahlen sind
keine Fertigstellungsprozente. Der Snapshot-Zeitpunkt beschreibt den Beobachter;
die letzte Auftragsmeldung beschreibt den Job. Eine abgelaufene Agenten-Lease
erscheint als **Wiederanlauf nötig**, auch wenn der alte gespeicherte Status
noch `running` lautet. Eine fachliche Ergebnispruefung bleibt davon getrennt.

Wartepositionen gelten fuer die globale FIFO-Reihenfolge der freigegebenen
Agentenprojekt-Queues. Ein bereits laufender Job geht diesen Wartepositionen
voraus. Pausierte Projekte erhalten keine vorgetaeuschte Startposition.
`held` bedeutet bei einer freigegebenen Queue lediglich, dass der Lauf wartet.

Der separate Gastdienst `schreibai-agent-work-monitor.service` schreibt alle
fuenf Sekunden nach `Shared/agent-queue-monitor-20261030/monitor-snapshot.json`.
Die Jobdatenbank wird mit SQLite `mode=ro` und `query_only` gelesen; die
Hauptdatei ist im Dienst zusaetzlich schreibgeschuetzt eingebunden. SQLite darf
im Statusverzeichnis seine WAL-/SHM-Sperrdateien anlegen und verwenden.
Prompts, Quellen, Modellantworten und Tokens werden nicht exportiert.
Bei einem Lese- oder Mountfehler bleibt der letzte Stand erhalten und veraltet
sichtbar. Der Monitor fuehrt weder Wiederaufnahme noch Modellaufrufe aus.

Bereits offene Desktopfenster erkennen die neue Quelle automatisch. Fuer die
erweiterten Detailzeilen und die neue Wiederanlaufbeschriftung ist der neue
Desktop-Build zu starten. Bestehende Fenster werden wegen moeglicher offener
Arbeit nicht automatisch beendet. Ein individuell gewaehlter Statusordner muss
den neuen Snapshot enthalten; der Standardordner `Eigene AI/Shared` tut dies.

Vollstaendige Betriebsnachweise, Queueidentitaeten und Rueckfallbeschreibung:
`C:/KI Arbeitsbereich/Aenderungen-2026-10-30-Agent-Queue/UMSETZUNG.md`.

## Pruefung

`Build-KI.ps1` baut das Desktop-Paket. `tests/Run-WorkQueueTests.ps1` prueft
Statuswechsel, parallele Rueckmeldungen, den Snapshot-Vertrag, Fehler/Veraltung,
Wiederverbindung und JavaFX-Ansichten in normaler und schmaler Groesse mit
synthetischen Dateien. Bestehende Story-, Chat- und Agententests pruefen die
unveraenderten Aufrufe und Arbeitsablaeufe.

## Zeitspalten (30. Oktober 2026)

Beide Queue-Tabellen zeigen **Beginn** und **Abschluss** mit Datum, Uhrzeit und
lokaler Zeitzone. Die Details trennen Anlage, Ausführungsbeginn, Abschluss und
letzte Meldung. Bei Agenten stammen die Grenzen aus dem dauerhaften Ereignisjournal,
bei n8n aus `startedAt`/`stoppedAt`. Lokale Aktivitäten merken sich den ersten
Wechsel in Bearbeitung und den terminalen Abschluss. Für vom Agenten beobachtete
Aufträge werden dessen Serverzeiten übernommen, nicht die Desktop-Beobachtungszeit.

Ältere externe Statusdateien ohne `startedAt`/`finishedAt` bleiben lesbar und
zeigen fehlende Belege statt geschätzter Zeiten. Bei Dolphin-Metadaten wird das
vorhandene Ende angezeigt; der bisherige Endpoint liefert keinen gesonderten
Ausführungsbeginn. Dort wird die Anlage deshalb nicht als Beginn umbenannt.
Dies ändert die inhaltliche Speicherung oder die Sichtbarkeit der Quellen nicht.
