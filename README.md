# Bildpuzzle (AuroraCraft)

Zerlegt ein Bild in Breite×Höhe Minecraft-Karten (je 128×128 px), verteilt die Teile gemischt an Spieler
und prüft, ob sie in den Item-Frames richtig liegen. Nur Paper-API (26.3), keine NMS, keine Fremdbibliotheken.
Eigener Code – ersetzt ImageOnMap (QuartzLib läuft nicht mehr auf 26.x).

## Befehle (`/puzzle`, Recht `bildpuzzle.admin`)
- `/puzzle bilder` – Bilder in `plugins/Bildpuzzle/bilder/` (png, jpg, gif, bmp)
- `/puzzle erstellen <name> <datei> <breite> <höhe>` – Vorlage, z. B. `/puzzle erstellen herz herz.png 8 8`
- `/puzzle arena setzen` – Buzzer-Knopf anschauen: erkennt alle 8×8-Felder aus **smooth_quartz** rund um den Buzzer (Radius 64) und legt Rahmen darauf; `/puzzle arena info|leeren`
- `/puzzle starten <name> <alle|spieler...>` – **jeder Spieler bekommt sein eigenes Exemplar** (eigene Karten-IDs), gemischt in einem Bündel (64 Teile pro Bündel); die Zeit läuft ab jetzt
- `/puzzle rahmen <alle|spieler...> [anzahl]` – Item Frames verteilen (Standard 64)
- `/puzzle loesung <name>` – eigenes Exemplar sortiert (Vorschau, ohne Wertung)
- `/puzzle pruefen` – Puzzleteil in einem Rahmen anschauen → Stand des Spielers
- `/puzzle ergebnis <name>` – Rangliste nach Zeit; `/puzzle reset <name>` – neue Runde
- `/puzzle liste`, `/puzzle loeschen <name>`

**Mit Arena:** jeder Spieler bekommt ein Feld, sein Inventar wird geleert und er wird hingebracht; Teile legen/drehen/herausnehmen nur auf dem eigenen Feld (Admins: schleichend), Rahmen sind unzerstörbar. Abgabe per **Buzzer**: richtig → Zeit + Platz für alle, falsch → 15 s Sperre.

**Ohne Arena:** fertige Puzzles werden automatisch erkannt (Wand oder Boden, alle Teile gleich gedreht) und mit Zeit und Platz für alle angesagt.

Puzzles stehen in `puzzles.yml` und werden nach einem Neustart wieder gezeichnet (Bilddatei muss liegen bleiben).

## Bauen (auf dem Server)
`bash build.sh /opt/minecraft/event`
