package net.auroracraft.bildpuzzle;

import java.awt.Color;
import java.awt.image.BufferedImage;

import org.bukkit.entity.Player;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

/** Zeichnet ein 128×128-Bild einmalig auf eine Karte (für alle Spieler gleich). */
final class KachelRenderer extends MapRenderer {

    private final BufferedImage bild;
    private boolean fertig;

    KachelRenderer(BufferedImage bild) {
        super(false);
        this.bild = bild;
    }

    @Override
    public void render(MapView view, MapCanvas canvas, Player player) {
        if (fertig) {
            return;
        }
        for (int x = 0; x < 128; x++) {
            for (int y = 0; y < 128; y++) {
                int argb = bild.getRGB(x, y);
                if ((argb >>> 24) < 128) {
                    continue; // transparent lassen
                }
                canvas.setPixelColor(x, y, new Color(argb, false));
            }
        }
        fertig = true;
    }
}
