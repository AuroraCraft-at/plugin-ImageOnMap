# Bildpuzzle (AuroraCraft)

Zerlegt ein Bild in Breite×Höhe Minecraft-Karten (je 128×128 px), verteilt die Teile gemischt an Spieler
und prüft, ob sie in den Item-Frames richtig liegen. Nur Paper-API (26.3), keine NMS, keine Fremdbibliotheken.
Eigener Code – ersetzt ImageOnMap (QuartzLib läuft nicht mehr auf 26.x).

## Befehle (`/puzzle`, Recht `bildpuzzle.admin`)
- `/puzzle bilder` – Bilder in `plugins/Bildpuzzle/bilder/` (png, jpg, gif, bmp)
- `/puzzle erstellen <name> <datei> <breite> <höhe>` – z. B. `/puzzle erstellen herz herz.png 8 8`
- `/puzzle geben <name> [spieler...]` – alle Teile gemischt, reihum an die Spieler
- `/puzzle loesung <name>` – Teile sortiert (Zeile für Zeile von oben links) an dich
- `/puzzle pruefen <name>` – oberen linken Rahmen anschauen; Wand oder Boden (Boden: Bildoberkante in Blickrichtung)
- `/puzzle liste`, `/puzzle loeschen <name>`

Puzzles stehen in `puzzles.yml` und werden nach einem Neustart wieder gezeichnet (Bilddatei muss liegen bleiben).

## Bauen (auf dem Server)
`bash build.sh /opt/minecraft/event`
