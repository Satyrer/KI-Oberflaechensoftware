# Textprofilanalyse im Desktop

Unter **Textprofilanalyse → TXT-Datei öffnen…** eine lokale UTF-8-Datei bis 2 MiB auswählen. Die Oberfläche zeigt alle Wortvorkommen und die Zahl verschiedener Wortformen. Groß-/Kleinschreibung wird vereinheitlicht, gebeugte Formen bleiben verschieden. Reine Zahlen zählen nicht als Wörter. Bindestriche und Apostrophe innerhalb eines Worts bleiben erhalten.

- **Wortwolke:** Bis zu 48 häufige Wörter, nach Häufigkeit unterschiedlich groß und kräftig. Ein Klick öffnet das Wortschloss.
- **Häufigkeitstabelle:** Absolute Anzahl und prozentualer Anteil; nach Spalten sortierbar und nach Wort filtern. Doppelklick oder Eingabetaste am gewählten Eintrag öffnet das Wortschloss.
- **Wortnachbarn:** Die beiden Räder vor und nach dem Bezugswort über Schaltflächen, Mausrad oder Tastatur drehen. Die Häufigkeit gilt je Seite, nicht für die Kombination beider Seiten. Punkt, Frage- und Ausrufezeichen, Ellipse und Leerzeilen trennen den Kontext; Abkürzungen werden noch nicht gesondert behandelt.
- **Abschnitte:** Balancierte runde Klammern und gängige Paarungen für Anführungszeichen werden in der Anzeige gezählt. Ob eine markierte Passage wörtliche Rede, ein Zitat oder ein anders gemeinter Ausdruck ist, wird noch nicht klassifiziert.

Der Inhalt bleibt in diesem Tab im Arbeitsspeicher; es erfolgt kein Upload, kein Modellaufruf und keine Speicherung der Datei durch diesen Tab. **Analyse leeren** verwirft die Anzeige.

## Prüfung unter Windows

`Build-KI.ps1` ausführen und danach `tests/Run-TextProfileTests.ps1`. Der Test startet JavaFX, lädt die echte Haupt-FXML, importiert einen synthetischen TXT über denselben Importpfad wie der Dateidialog und prüft Zählung, Wortwolke, Tabelle, Drehräder und Löschen der Anzeige. Die Testdateien liegen im erzeugten Prüfverzeichnis; keine privaten Texte verwenden.
