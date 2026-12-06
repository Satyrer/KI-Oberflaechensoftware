# Dokumentation

Dieser Ordner enthaelt die projektnahe Dokumentation zur KI-Oberflaechensoftware.

Aktiver Projektstand seit 8. Oktober 2026:
`C:\KI Arbeitsbereich\Eigene AI\Projekt\KI Oberflaechensoftware`.
In IntelliJ diesen Ordner oeffnen und `KI Chat starten` verwenden.
Die kurze Startanleitung steht in [HIER-STARTEN.txt](../HIER-STARTEN.txt).
Der fruehere IdeaProjects-Ordner bleibt ausschliesslich als Rueckfall erhalten.

## Einstieg

Für die nächste Desktopfassung sind Agentenwahl, Dokument- und OCR-Eingaben, Fachmodule und kontextgebundene Fortsetzungen im zentralen Backlog geplant. Dort stehen der geprüfte Funktionsbestand und die Abnahmefälle für die installierte Anwendung. [Plan UI-01 bis UI-06](<../../../../00_Backlog/2026-11-21-KI-Oberflaeche/Plan.md>)

Im Tab **Module** findest du die registrierten Backendmodule. Wähle einen Eintrag, um seine Modulversion, die API-Version, den Integrationsstand und die Abhängigkeiten zu sehen. Unter **Dokumentation** öffnet sich der hinterlegte Text. Mit **Register aktualisieren** liest du Änderungen ein. **Auftragsübersicht öffnen** wechselt zur bestehenden Queue. Die Daten stammen aus dem [zentralen Modulregister](../../eigene-ai-rag/tools/module-registry/modules.json).

Der Betriebszustand mit UTC-Zeit stammt aus `module-status.json` neben dem Register. Jede Messung gehört über den SHA-256-Wert zu genau einem Katalogstand. Fehlt eine gültige Messung oder ist sie fünf Minuten alt, zeigt die Oberfläche „Betriebszustand unbekannt“. Eine Zeitangabe von mehr als fünf Sekunden in der Zukunft gilt als ungültig.

- [Bildkatalog und JoyCaption-Modellwahl](bildkatalog.md) beschreibt das Vorbereiten eines Bildauftrags für die lokale VM.

- [Queue-Anzeige](queue-anzeige.md): laufende und wartende Arbeiten im gemeinsamen Anwendungstab, Statusquellen und Abdeckungsgrenzen.
- [Dolphin ohne Speicherung](dolphin-anzeige-ohne-speichern.txt): getrennte Anzeige ohne Chatverlauf sowie die bewusst waehlbare gespeicherte Variante.

- [Programmieragent](agentenansicht.md): Auftrag, lange Laufzeiten, Dokumentfreigaben, UML, vollständiger Review und bewusst bestätigte Übernahme (Phase I-03).

- [Modellwahl ab 16. Oktober](modellwahl-20261016.txt): Automatik und gezielte Auswahl in Chat, Story und Transkriptstrukturierung, gespeicherte Auswahl, Modellnachweise, Desktop-Starter und Tests.
- [Benutzerhandbuch](benutzerhandbuch.md): Bedienung, lokale Konfiguration, Chatfunktionen, Media- und Transkriptionsfunktionen.
- [Media- und Transkriptionsfunktionen](media-transkription.md): Detailbeschreibung fuer Video-zu-Sound, Sound-zu-TXT und n8n-Transkription.

- [Story-Arbeitsbereich](story-arbeitsbereich.txt): Projektbriefing, Kontextaufbau, Szenen, sichtbare Vorschlagspruefung, Wiederaufnahme und Aenderungsnachweise (8. Oktober 2026).

Modellkritik kann einen Vorschlag als menschlich zu pruefen kennzeichnen.
Solche Hinweise bleiben sichtbar und gespeichert; sie loesen kein automatisches
Umschreiben aus. Technisch fehlerhafte Auftraege liefern keine uebernehmbaren
Aenderungen. Jede Uebernahme erfolgt bewusst im sichtbaren Vergleich.

## Betrieb

- [KI-VM-Status](betrieb/ki-vm-status.md): letzter bekannter VM-Stand, offene Pruefpunkte und Nachpruefung.

## Workflows

- [Workflow-Kopien](workflows/README.md): Ablage der n8n-Workflow-Exporte, die zur Java-Oberflaeche gehoeren.

## Ablageregeln

- Bedienungs- und Entwicklerhinweise bleiben im Benutzerhandbuch.
- Fachliche Detailseiten liegen direkt unter `docs/`.
- Betriebsnotizen liegen unter `docs/betrieb/`.
- n8n-Workflow-Exporte liegen gesammelt unter `docs/workflows/`.
- Deploy-Pakete und Installationsskripte bleiben unter `deploy/`.

## Aufbau seit 22. November 2026

Das Hauptfenster ist in vier Bereiche gegliedert: **KI Chat**, **Agenten** (Auftragszentrale, Programmieragent, Story bauen),
**Medien** (Video zu Sound, Sound zu TXT, Bildkatalog) und **System** (Agentenraum, Queue, Module).

**Auftragszentrale.**
- *Story-Test* öffnen, den Beispieltext bei Bedarf ersetzen und **Story-Test starten** wählen.
  Der Test nutzt standardmäßig das Projekt `story-abnahme` und das Modell `mistral-rag`.
  Für eine Fortsetzung die Auftragsart wechseln und den Schreibauftrag eintragen. Die stabile
  Auftrags-ID, der Status und der geprüfte Bericht erscheinen im selben Reiter. Mit derselben
  Testquelle und Auftragsart lässt sich ein früherer Bericht über **Auftrag abrufen** wieder öffnen.
  Ein weiterer Start nach Abschluss erzeugt eine eigene Testwiederholung.
- *Story mit Dokument*: PDF, Bild oder UTF-8-Text wählen, im netzlosen Dokumentworker der VM prüfen, je Seite native Textschicht,
  OCR oder Text wählen, Sichtentscheidung binden und Index- sowie Fortsetzungsauftrag an den Storyagenten senden. Berichtspaket
  mit Original, Prüfbericht, Sichtentscheidung, Eingabebindung und Annahmebelegen unter `00_Auswertungen und Ausgaben/00_Ausgaben/Desktop-Dokumentstrecke`.
- *Aufträge*: Liste, Status, Ergebnis, Ereignisse und Abbruch für Story und Sport über die stabile Auftrags-ID.
- *Sportauftrag*: JSON-Auftrag für ein Video im registrierten Medieneingang.
- *Blender-Werkzeug*: feste Operationen im Agentenraum, Vorschaubilder und Quittung unter `00_Ausgaben/Desktop-Blender`.

**Agentenraum.** Zustand aller Agenten, Notaus mit Sperre, Freigabe, Start und Stopp je Agent.

Projektschlüssel werden im Feld eingegeben oder aus einer lokalen Datei gelesen (`agent.story.tokenFile`, `agent.sport.tokenFile`
in `config/local.properties`); sie werden nicht gespeichert oder protokolliert. Tests: `tests/Run-AgentCenterTests.ps1`.
[Betrieb im Gast](../../eigene-ai-rag/tools/agentenraum/README.md)

- [Textprofilanalyse: TXT, Wortwolke und Wortschloss](textprofilanalyse.md)
