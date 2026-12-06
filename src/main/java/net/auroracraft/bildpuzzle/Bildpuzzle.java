package net.auroracraft.bildpuzzle;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Bildpuzzle – jeder Spieler bekommt sein eigenes Exemplar (eigene Karten-IDs) eines Bildes,
 * zerlegt in Breite×Höhe Teile, gemischt in Bündeln. Fertige Puzzles werden automatisch erkannt
 * und mit Zeit und Platz angesagt. Nur Paper-API, keine NMS.
 */
public final class Bildpuzzle extends JavaPlugin implements Listener {

    private static final int K = 128;
    private static final int BUENDEL = 64;
    private static final List<String> UNTER = List.of("bilder", "erstellen", "starten", "rahmen", "loesung", "pruefen",
            "ergebnis", "reset", "liste", "loeschen");

    /** Vorlage: Bild + Größe. */
    private record Puzzle(String name, String datei, int breite, int hoehe) { }

    /** Exemplar eines Spielers. */
    private static final class Instanz {
        final String puzzle;
        final UUID spieler;
        final String spielerName;
        final List<Integer> ids;
        final long start;
        long geloest;

        Instanz(String puzzle, UUID spieler, String spielerName, List<Integer> ids, long start, long geloest) {
            this.puzzle = puzzle;
            this.spieler = spieler;
            this.spielerName = spielerName;
            this.ids = ids;
            this.start = start;
            this.geloest = geloest;
        }

        String schluessel() {
            return puzzle + ":" + spieler;
        }
    }

    /** Karte → Exemplar + Position. */
    private record Teil(Instanz instanz, int index) { }

    private final Map<String, Puzzle> puzzles = new LinkedHashMap<>();
    private final Map<String, Instanz> instanzen = new LinkedHashMap<>();
    private final Map<Integer, Teil> teile = new HashMap<>();
    private final Map<String, BufferedImage[]> kachelCache = new HashMap<>();
    private File bilderOrdner;
    private File datenDatei;

    @Override
    public void onEnable() {
        bilderOrdner = new File(getDataFolder(), "bilder");
        bilderOrdner.mkdirs();
        datenDatei = new File(getDataFolder(), "puzzles.yml");
        laden();
        getServer().getPluginManager().registerEvents(this, this);
        // Renderer erst nach dem Laden der Welten anhängen
        Bukkit.getScheduler().runTask(this, () -> {
            int n = 0;
            for (Instanz in : instanzen.values()) {
                try {
                    anhaengen(in);
                    n++;
                } catch (IOException e) {
                    getLogger().warning("Puzzle " + in.puzzle + " (" + in.spielerName + "): " + e.getMessage());
                }
            }
            getLogger().info(puzzles.size() + " Puzzle(s), " + n + " Spieler-Exemplar(e) geladen.");
        });
    }

    // ================================================================ Befehle

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("bildpuzzle.admin")) {
            msg(s, "§cDafür hast du keine Berechtigung.");
            return true;
        }
        if (a.length == 0) {
            hilfe(s, label);
            return true;
        }
        try {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "bilder" -> bilder(s);
                case "erstellen" -> erstellen(s, a);
                case "starten" -> starten(s, a);
                case "rahmen" -> rahmen(s, a);
                case "loesung" -> loesung(s, a);
                case "pruefen" -> pruefenBefehl(s);
                case "ergebnis" -> ergebnis(s, a);
                case "reset" -> reset(s, a);
                case "liste" -> liste(s);
                case "loeschen" -> loeschen(s, a);
                default -> hilfe(s, label);
            }
        } catch (IOException e) {
            msg(s, "§cBild konnte nicht gelesen werden: " + e.getMessage());
        }
        return true;
    }

    private void hilfe(CommandSender s, String l) {
        msg(s, "§6§lBildpuzzle");
        msg(s, "§e/" + l + " bilder §7– Bilder in plugins/Bildpuzzle/bilder/");
        msg(s, "§e/" + l + " erstellen <name> <datei> <breite> <höhe> §7– Vorlage anlegen");
        msg(s, "§e/" + l + " starten <name> <alle|spieler...> §7– jeder bekommt sein eigenes, gemischtes Puzzle");
        msg(s, "§e/" + l + " rahmen <alle|spieler...> [anzahl] §7– Rahmen verteilen (Standard 64)");
        msg(s, "§e/" + l + " loesung <name> §7– eigenes Exemplar sortiert (Vorschau)");
        msg(s, "§e/" + l + " pruefen §7– ein Teil im Puzzle anschauen, Stand anzeigen");
        msg(s, "§e/" + l + " ergebnis <name> §7| §e/" + l + " reset <name> §7| §e/" + l + " liste §7| §e/" + l + " loeschen <name>");
    }

    private void bilder(CommandSender s) {
        String[] n = bilderOrdner.list((d, x) -> x.matches("(?i).*\\.(png|jpe?g|gif|bmp)"));
        if (n == null || n.length == 0) {
            msg(s, "§7Keine Bilder in plugins/Bildpuzzle/bilder/");
            return;
        }
        Arrays.sort(n);
        msg(s, "§6Bilder: §f" + String.join(", ", n));
    }

    private void erstellen(CommandSender s, String[] a) throws IOException {
        if (a.length < 5) {
            msg(s, "§c/puzzle erstellen <name> <datei> <breite> <höhe>");
            return;
        }
        String name = a[1].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_\\-]{1,32}")) {
            msg(s, "§cName nur aus a-z, 0-9, _ und - (max. 32 Zeichen).");
            return;
        }
        if (puzzles.containsKey(name)) {
            msg(s, "§cPuzzle '" + name + "' gibt es schon (erst löschen).");
            return;
        }
        File f = bildDatei(a[2]);
        if (f == null) {
            msg(s, "§cBild '" + a[2] + "' nicht gefunden. §7/puzzle bilder");
            return;
        }
        int b;
        int h;
        try {
            b = Integer.parseInt(a[3]);
            h = Integer.parseInt(a[4]);
        } catch (NumberFormatException e) {
            msg(s, "§cBreite und Höhe müssen Zahlen sein.");
            return;
        }
        if (b < 1 || h < 1 || b * h > 256) {
            msg(s, "§cBreite×Höhe muss zwischen 1 und 256 Teilen liegen.");
            return;
        }
        Puzzle pz = new Puzzle(name, f.getName(), b, h);
        kacheln(pz); // prüft das Bild und füllt den Cache
        puzzles.put(name, pz);
        speichern();
        msg(s, "§aVorlage §e" + name + " §aangelegt: " + b + "×" + h + " = " + (b * h) + " Teile aus " + f.getName());
        msg(s, "§7Starten: §f/puzzle starten " + name + " alle");
    }

    private void starten(CommandSender s, String[] a) throws IOException {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        List<Player> ziel = spieler(s, a, 2);
        if (ziel == null) {
            return;
        }
        BufferedImage[] k = kacheln(pz);
        int teileAnzahl = pz.breite() * pz.hoehe();
        for (Player p : ziel) {
            entfernen(instanzen.get(pz.name() + ":" + p.getUniqueId()));
            List<Integer> ids = new ArrayList<>();
            World w = p.getWorld();
            for (int i = 0; i < teileAnzahl; i++) {
                MapView v = Bukkit.createMap(w);
                vorbereiten(v, k[i]);
                ids.add(v.getId());
            }
            Instanz in = new Instanz(pz.name(), p.getUniqueId(), p.getName(), ids, System.currentTimeMillis(), 0);
            merken(in);
            List<Integer> reihenfolge = new ArrayList<>();
            for (int i = 0; i < teileAnzahl; i++) {
                reihenfolge.add(i);
            }
            Collections.shuffle(reihenfolge);
            List<ItemStack> stuecke = new ArrayList<>();
            for (int idx : reihenfolge) {
                stuecke.add(teilItem(in, idx));
            }
            for (ItemStack bnd : buendel(stuecke, pz.name())) {
                gib(p, bnd);
            }
            msg(p, "§6§lBildpuzzle §e" + pz.name() + "§6: Deine " + teileAnzahl + " Teile sind im Bündel. §7Rechtsklick mit dem Bündel nimmt ein Teil heraus.");
            msg(p, "§7Lege das Bild " + pz.breite() + "×" + pz.hoehe() + " in Rahmen zusammen – die Zeit läuft!");
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        }
        speichern();
        msg(s, "§aPuzzle §e" + pz.name() + " §agestartet für " + ziel.size() + " Spieler (" + (ziel.size() * teileAnzahl) + " Karten).");
    }

    private void rahmen(CommandSender s, String[] a) {
        List<Player> ziel = spieler(s, a, 1);
        if (ziel == null) {
            return;
        }
        int n = 64;
        if (a.length >= 3 && a[a.length - 1].matches("\\d{1,3}")) {
            n = Math.max(1, Math.min(256, Integer.parseInt(a[a.length - 1])));
        }
        for (Player p : ziel) {
            int rest = n;
            while (rest > 0) {
                int st = Math.min(64, rest);
                gib(p, new ItemStack(Material.ITEM_FRAME, st));
                rest -= st;
            }
        }
        msg(s, "§a" + n + " Rahmen an " + ziel.size() + " Spieler verteilt.");
    }

    private void loesung(CommandSender s, String[] a) throws IOException {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        if (!(s instanceof Player p)) {
            msg(s, "§cNur im Spiel.");
            return;
        }
        Instanz in = instanzen.get(pz.name() + ":" + p.getUniqueId());
        if (in == null) {
            BufferedImage[] k = kacheln(pz);
            List<Integer> ids = new ArrayList<>();
            for (BufferedImage img : k) {
                MapView v = Bukkit.createMap(p.getWorld());
                vorbereiten(v, img);
                ids.add(v.getId());
            }
            in = new Instanz(pz.name(), p.getUniqueId(), p.getName(), ids, System.currentTimeMillis(), -1); // -1 = Vorschau, keine Wertung
            merken(in);
            speichern();
        }
        for (int i = 0; i < in.ids.size(); i++) {
            gib(p, teilItem(in, i));
        }
        msg(s, "§aDein Exemplar sortiert erhalten (Zeile für Zeile von oben links). §7Zählt nicht für die Rangliste.");
    }

    private void pruefenBefehl(CommandSender s) {
        if (!(s instanceof Player p)) {
            msg(s, "§cNur im Spiel.");
            return;
        }
        Entity e = p.getTargetEntity(8);
        if (!(e instanceof ItemFrame fr)) {
            msg(s, "§cSchau einen Rahmen mit einem Puzzleteil an (max. 8 Blöcke).");
            return;
        }
        Teil t = teil(fr.getItem());
        if (t == null) {
            msg(s, "§cIn diesem Rahmen liegt kein Puzzleteil.");
            return;
        }
        Puzzle pz = puzzles.get(t.instanz().puzzle);
        int gesamt = pz.breite() * pz.hoehe();
        int richtig = bewerten(fr, t, pz);
        msg(s, "§e" + t.instanz().spielerName + "§7: §e" + richtig + "§7/" + gesamt + " Teile richtig"
                + (t.instanz().geloest > 0 ? " §a(gelöst in " + zeit(t.instanz().geloest - t.instanz().start) + ")" : ""));
    }

    private void ergebnis(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        List<Instanz> fertig = new ArrayList<>();
        int offen = 0;
        for (Instanz in : instanzen.values()) {
            if (!in.puzzle.equals(pz.name())) {
                continue;
            }
            if (in.geloest > 0) {
                fertig.add(in);
            } else if (in.geloest == 0) {
                offen++;
            }
        }
        fertig.sort(Comparator.comparingLong(in -> in.geloest - in.start));
        msg(s, "§6§lErgebnis " + pz.name() + " §7(" + fertig.size() + " fertig, " + offen + " noch dabei)");
        int platz = 1;
        for (Instanz in : fertig) {
            msg(s, "§e" + platz++ + ". §f" + in.spielerName + " §7– " + zeit(in.geloest - in.start));
        }
    }

    private void reset(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        int n = 0;
        for (Instanz in : new ArrayList<>(instanzen.values())) {
            if (in.puzzle.equals(pz.name())) {
                entfernen(in);
                n++;
            }
        }
        speichern();
        msg(s, "§a" + n + " Exemplare von " + pz.name() + " zurückgesetzt. §7(alte Teile werden leer – Rahmen ggf. leeren)");
    }

    private void liste(CommandSender s) {
        if (puzzles.isEmpty()) {
            msg(s, "§7Keine Puzzles angelegt.");
            return;
        }
        for (Puzzle pz : puzzles.values()) {
            long n = instanzen.values().stream().filter(in -> in.puzzle.equals(pz.name())).count();
            msg(s, "§e" + pz.name() + " §7– " + pz.breite() + "×" + pz.hoehe() + ", Bild " + pz.datei() + ", " + n + " Spieler-Exemplar(e)");
        }
    }

    private void loeschen(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        for (Instanz in : new ArrayList<>(instanzen.values())) {
            if (in.puzzle.equals(pz.name())) {
                entfernen(in);
            }
        }
        puzzles.remove(pz.name());
        kachelCache.remove(pz.name());
        speichern();
        msg(s, "§aPuzzle " + pz.name() + " gelöscht.");
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (!s.hasPermission("bildpuzzle.admin")) {
            return List.of();
        }
        if (a.length == 1) {
            return filter(UNTER, a[0]);
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 2 && List.of("starten", "loesung", "ergebnis", "reset", "loeschen").contains(sub)) {
            return filter(new ArrayList<>(puzzles.keySet()), a[1]);
        }
        if (a.length == 3 && sub.equals("erstellen")) {
            String[] n = bilderOrdner.list();
            return n == null ? List.of() : filter(Arrays.asList(n), a[2]);
        }
        if ((a.length >= 3 && sub.equals("starten")) || (a.length >= 2 && sub.equals("rahmen"))) {
            List<String> n = new ArrayList<>();
            n.add("alle");
            Bukkit.getOnlinePlayers().forEach(p -> n.add(p.getName()));
            return filter(n, a[a.length - 1]);
        }
        return List.of();
    }

    // ================================================================ Automatische Erkennung

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof ItemFrame fr) {
            spaeterPruefen(fr);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSchlag(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof ItemFrame fr) {
            spaeterPruefen(fr);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBruch(HangingBreakEvent e) {
        if (e.getEntity() instanceof ItemFrame fr) {
            spaeterPruefen(fr);
        }
    }

    private void spaeterPruefen(ItemFrame fr) {
        Bukkit.getScheduler().runTask(this, () -> {
            if (!fr.isValid()) {
                return;
            }
            Teil t = teil(fr.getItem());
            if (t == null || t.instanz().geloest != 0) {
                return;
            }
            Puzzle pz = puzzles.get(t.instanz().puzzle);
            if (pz == null) {
                return;
            }
            if (bewerten(fr, t, pz) == pz.breite() * pz.hoehe()) {
                geloest(t.instanz());
            }
        });
    }

    private void geloest(Instanz in) {
        in.geloest = System.currentTimeMillis();
        speichern();
        long platz = instanzen.values().stream().filter(x -> x.puzzle.equals(in.puzzle) && x.geloest > 0).count();
        Bukkit.broadcast(LegacyComponentSerializer.legacySection().deserialize(
                "§6§l🏆 " + in.spielerName + " §ahat das Puzzle §e" + in.puzzle + " §ain §e" + zeit(in.geloest - in.start)
                        + " §agelöst – §6§lPlatz " + platz + "§a!"));
        Player p = Bukkit.getPlayer(in.spieler);
        if (p != null) {
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }
        getLogger().info("Gelöst: " + in.spielerName + " / " + in.puzzle + " / " + zeit(in.geloest - in.start) + " / Platz " + platz);
    }

    /**
     * Zählt richtig liegende Teile des Exemplars – ausgehend vom angeschauten/geänderten Rahmen.
     * Wand: Ausrichtung aus der Blickrichtung des Rahmens. Boden/Decke: alle vier Richtungen probieren.
     */
    private int bewerten(ItemFrame anker, Teil t, Puzzle pz) {
        BlockFace f = anker.getFacing();
        List<int[][]> richtungen = new ArrayList<>();
        switch (f) {
            case NORTH -> richtungen.add(new int[][]{{-1, 0, 0}, {0, -1, 0}});
            case SOUTH -> richtungen.add(new int[][]{{1, 0, 0}, {0, -1, 0}});
            case EAST -> richtungen.add(new int[][]{{0, 0, -1}, {0, -1, 0}});
            case WEST -> richtungen.add(new int[][]{{0, 0, 1}, {0, -1, 0}});
            default -> {
                for (BlockFace oben : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)) {
                    BlockFace r = rechtsVon(oben);
                    richtungen.add(new int[][]{{r.getModX(), 0, r.getModZ()}, {-oben.getModX(), 0, -oben.getModZ()}});
                }
            }
        }
        int ax = t.index() % pz.breite();
        int ay = t.index() / pz.breite();
        Block ab = anker.getLocation().getBlock();
        int bestes = 0;
        for (int[][] rd : richtungen) {
            int[] r = rd[0];
            int[] d = rd[1];
            Block ursprung = ab.getRelative(-(r[0] * ax + d[0] * ay), -(r[1] * ax + d[1] * ay), -(r[2] * ax + d[2] * ay));
            int richtig = 0;
            for (int y = 0; y < pz.hoehe(); y++) {
                for (int x = 0; x < pz.breite(); x++) {
                    Block b = ursprung.getRelative(r[0] * x + d[0] * y, r[1] * x + d[1] * y, r[2] * x + d[2] * y);
                    ItemFrame fr = rahmen(b, f);
                    if (fr == null || fr.getRotation() != anker.getRotation()) {
                        continue;
                    }
                    Teil tt = teil(fr.getItem());
                    if (tt != null && tt.instanz() == t.instanz() && tt.index() == y * pz.breite() + x) {
                        richtig++;
                    }
                }
            }
            bestes = Math.max(bestes, richtig);
        }
        return bestes;
    }

    // ================================================================ Hilfen

    private Puzzle puzzle(CommandSender s, String[] a) {
        if (a.length < 2) {
            msg(s, "§cPuzzle-Namen angeben. §7/puzzle liste");
            return null;
        }
        Puzzle pz = puzzles.get(a[1].toLowerCase(Locale.ROOT));
        if (pz == null) {
            msg(s, "§cPuzzle '" + a[1] + "' gibt es nicht. §7/puzzle liste");
        }
        return pz;
    }

    /** Spieler ab Argument {@code ab}; "alle" = alle Online-Spieler; leer = Absender. Zahlen am Ende werden übersprungen. */
    private List<Player> spieler(CommandSender s, String[] a, int ab) {
        List<Player> ziel = new ArrayList<>();
        for (int i = ab; i < a.length; i++) {
            if (a[i].equalsIgnoreCase("alle")) {
                ziel.addAll(Bukkit.getOnlinePlayers());
                continue;
            }
            if (a[i].matches("\\d{1,3}") && i == a.length - 1) {
                continue;
            }
            Player t = Bukkit.getPlayerExact(a[i]);
            if (t == null) {
                msg(s, "§cSpieler " + a[i] + " ist nicht online.");
                return null;
            }
            if (!ziel.contains(t)) {
                ziel.add(t);
            }
        }
        if (ziel.isEmpty()) {
            if (s instanceof Player p) {
                ziel.add(p);
            } else {
                msg(s, "§cSpieler angeben (oder 'alle').");
                return null;
            }
        }
        return ziel;
    }

    private File bildDatei(String n) {
        File f = new File(bilderOrdner, n);
        try {
            if (f.isFile() && f.getCanonicalFile().getParentFile().equals(bilderOrdner.getCanonicalFile())) {
                return f;
            }
        } catch (IOException ignored) {
            // ungültiger Pfad
        }
        return null;
    }

    private BufferedImage[] kacheln(Puzzle pz) throws IOException {
        BufferedImage[] k = kachelCache.get(pz.name());
        if (k != null) {
            return k;
        }
        File f = bildDatei(pz.datei());
        if (f == null) {
            throw new IOException("Datei " + pz.datei() + " fehlt");
        }
        BufferedImage src = ImageIO.read(f);
        if (src == null) {
            throw new IOException("kein unterstütztes Bildformat");
        }
        int b = pz.breite();
        int h = pz.hoehe();
        int bw = b * K;
        int bh = h * K;
        double sk = Math.max((double) bw / src.getWidth(), (double) bh / src.getHeight());
        int sw = (int) Math.ceil(src.getWidth() * sk);
        int sh = (int) Math.ceil(src.getHeight() * sk);
        BufferedImage gross = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gross.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, (bw - sw) / 2, (bh - sh) / 2, sw, sh, null);
        g.dispose();
        k = new BufferedImage[b * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < b; x++) {
                k[y * b + x] = gross.getSubimage(x * K, y * K, K, K);
            }
        }
        kachelCache.put(pz.name(), k);
        return k;
    }

    private void vorbereiten(MapView v, BufferedImage k) {
        for (MapRenderer r : new ArrayList<>(v.getRenderers())) {
            v.removeRenderer(r);
        }
        v.setTrackingPosition(false);
        v.setUnlimitedTracking(false);
        v.setScale(MapView.Scale.CLOSEST);
        v.addRenderer(new KachelRenderer(k));
    }

    @SuppressWarnings("deprecation")
    private void anhaengen(Instanz in) throws IOException {
        Puzzle pz = puzzles.get(in.puzzle);
        if (pz == null) {
            throw new IOException("Vorlage fehlt");
        }
        BufferedImage[] k = kacheln(pz);
        for (int i = 0; i < in.ids.size() && i < k.length; i++) {
            MapView v = Bukkit.getMap(in.ids.get(i));
            if (v != null) {
                vorbereiten(v, k[i]);
            }
        }
    }

    private void merken(Instanz in) {
        instanzen.put(in.schluessel(), in);
        for (int i = 0; i < in.ids.size(); i++) {
            teile.put(in.ids.get(i), new Teil(in, i));
        }
    }

    private void entfernen(Instanz in) {
        if (in == null) {
            return;
        }
        instanzen.remove(in.schluessel());
        for (int id : in.ids) {
            teile.remove(id);
        }
    }

    @SuppressWarnings("deprecation")
    private ItemStack teilItem(Instanz in, int idx) {
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        MapMeta m = (MapMeta) it.getItemMeta();
        m.setMapView(Bukkit.getMap(in.ids.get(idx)));
        m.displayName(Component.text("Puzzleteil", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        it.setItemMeta(m);
        return it;
    }

    private static List<ItemStack> buendel(List<ItemStack> stuecke, String name) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < stuecke.size(); i += BUENDEL) {
            ItemStack b = new ItemStack(Material.BUNDLE);
            BundleMeta m = (BundleMeta) b.getItemMeta();
            m.setItems(new ArrayList<>(stuecke.subList(i, Math.min(stuecke.size(), i + BUENDEL))));
            m.displayName(Component.text("Puzzle " + name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            b.setItemMeta(m);
            out.add(b);
        }
        return out;
    }

    private Teil teil(ItemStack it) {
        if (it == null || it.getType() != Material.FILLED_MAP || !(it.getItemMeta() instanceof MapMeta m) || !m.hasMapView()) {
            return null;
        }
        MapView v = m.getMapView();
        return v == null ? null : teile.get(v.getId());
    }

    private static ItemFrame rahmen(Block b, BlockFace f) {
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.6, 0.6, 0.6)) {
            if (e instanceof ItemFrame fr && fr.getFacing() == f && fr.getLocation().getBlock().equals(b)) {
                return fr;
            }
        }
        return null;
    }

    private static BlockFace rechtsVon(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
    }

    private static void gib(Player p, ItemStack it) {
        for (ItemStack rest : p.getInventory().addItem(it).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    private static String zeit(long ms) {
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static List<String> filter(List<String> l, String pre) {
        String p = pre.toLowerCase(Locale.ROOT);
        return l.stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }

    private static void msg(CommandSender s, String text) {
        s.sendMessage(LegacyComponentSerializer.legacySection().deserialize(text));
    }

    // ================================================================ Speicher

    private void laden() {
        if (!datenDatei.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(datenDatei);
        ConfigurationSection ps = y.getConfigurationSection("puzzles");
        if (ps != null) {
            for (String n : ps.getKeys(false)) {
                ConfigurationSection c = ps.getConfigurationSection(n);
                if (c != null) {
                    puzzles.put(n, new Puzzle(n, c.getString("datei", ""), c.getInt("breite"), c.getInt("hoehe")));
                }
            }
        }
        ConfigurationSection is = y.getConfigurationSection("instanzen");
        if (is != null) {
            for (String n : is.getKeys(false)) {
                ConfigurationSection pn = is.getConfigurationSection(n);
                if (pn == null || !puzzles.containsKey(n)) {
                    continue;
                }
                for (String u : pn.getKeys(false)) {
                    ConfigurationSection c = pn.getConfigurationSection(u);
                    if (c == null) {
                        continue;
                    }
                    try {
                        merken(new Instanz(n, UUID.fromString(u), c.getString("spieler", "?"), c.getIntegerList("ids"),
                                c.getLong("start"), c.getLong("geloest")));
                    } catch (IllegalArgumentException ignored) {
                        // kaputte UUID überspringen
                    }
                }
            }
        }
    }

    private void speichern() {
        YamlConfiguration y = new YamlConfiguration();
        for (Puzzle pz : puzzles.values()) {
            String p = "puzzles." + pz.name() + ".";
            y.set(p + "datei", pz.datei());
            y.set(p + "breite", pz.breite());
            y.set(p + "hoehe", pz.hoehe());
        }
        for (Instanz in : instanzen.values()) {
            String p = "instanzen." + in.puzzle + "." + in.spieler + ".";
            y.set(p + "spieler", in.spielerName);
            y.set(p + "ids", in.ids);
            y.set(p + "start", in.start);
            y.set(p + "geloest", in.geloest);
        }
        try {
            y.save(datenDatei);
        } catch (IOException e) {
            getLogger().warning("puzzles.yml konnte nicht gespeichert werden: " + e.getMessage());
        }
    }
}
