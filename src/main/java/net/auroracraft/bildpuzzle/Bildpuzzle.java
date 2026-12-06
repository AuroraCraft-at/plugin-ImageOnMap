package net.auroracraft.bildpuzzle;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Bildpuzzle – zerlegt ein Bild in Breite×Höhe Karten, verteilt die Teile gemischt
 * und prüft, ob sie in den Rahmen richtig liegen. Nur Paper-API, keine NMS.
 */
public final class Bildpuzzle extends JavaPlugin implements TabCompleter {

    private static final int K = 128;
    private static final List<String> UNTER = List.of("erstellen", "geben", "loesung", "pruefen", "liste", "bilder", "loeschen");

    /** Gespeichertes Puzzle. */
    private record Puzzle(String name, String datei, int breite, int hoehe, List<Integer> ids) { }

    private final Map<String, Puzzle> puzzles = new LinkedHashMap<>();
    /** Karten-ID → Index im Puzzle (nur zum Prüfen). */
    private final Map<Integer, Integer> idIndex = new HashMap<>();
    private final Map<Integer, String> idPuzzle = new HashMap<>();
    private File bilderOrdner;
    private File datenDatei;

    @Override
    public void onEnable() {
        bilderOrdner = new File(getDataFolder(), "bilder");
        bilderOrdner.mkdirs();
        datenDatei = new File(getDataFolder(), "puzzles.yml");
        laden();
        // Renderer erst nach dem Laden der Welten anhängen
        Bukkit.getScheduler().runTask(this, () -> {
            for (Puzzle p : puzzles.values()) {
                try {
                    anhaengen(p);
                } catch (IOException e) {
                    getLogger().warning("Puzzle " + p.name() + ": Bild " + p.datei() + " nicht lesbar (" + e.getMessage() + ")");
                }
            }
            getLogger().info(puzzles.size() + " Puzzle(s) geladen.");
        });
    }

    // ---------------------------------------------------------------- Befehle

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
        String sub = a[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "erstellen" -> erstellen(s, a);
                case "geben" -> geben(s, a);
                case "loesung" -> loesung(s, a);
                case "pruefen" -> pruefen(s, a);
                case "liste" -> liste(s);
                case "bilder" -> bilder(s);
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
        msg(s, "§e/" + l + " erstellen <name> <datei> <breite> <höhe> §7– Puzzle anlegen");
        msg(s, "§e/" + l + " geben <name> [spieler...] §7– Teile gemischt verteilen");
        msg(s, "§e/" + l + " loesung <name> §7– Teile sortiert (Zeile für Zeile) an dich");
        msg(s, "§e/" + l + " pruefen <name> §7– oberen linken Rahmen anschauen, dann prüfen");
        msg(s, "§e/" + l + " liste §7| §e/" + l + " loeschen <name>");
    }

    private void erstellen(CommandSender s, String[] a) throws IOException {
        if (!(s instanceof Player p)) {
            msg(s, "§cNur im Spiel (die Karten gehören zur Welt, in der du stehst).");
            return;
        }
        if (a.length < 5) {
            msg(s, "§c/puzzle erstellen <name> <datei> <breite> <höhe>");
            return;
        }
        String name = a[1].toLowerCase(Locale.ROOT);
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
        BufferedImage[] kacheln = zerlegen(f, b, h);
        World w = p.getWorld();
        List<Integer> ids = new ArrayList<>();
        for (BufferedImage k : kacheln) {
            MapView v = Bukkit.createMap(w);
            vorbereiten(v, k);
            ids.add(v.getId());
        }
        Puzzle pz = new Puzzle(name, f.getName(), b, h, ids);
        merken(pz);
        speichern();
        msg(s, "§aPuzzle §e" + name + " §aangelegt: " + b + "×" + h + " = " + ids.size() + " Teile aus " + f.getName());
        msg(s, "§7Verteilen: §f/puzzle geben " + name + " <spieler...>");
    }

    private void geben(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        List<Player> ziel = new ArrayList<>();
        for (int i = 2; i < a.length; i++) {
            Player t = Bukkit.getPlayerExact(a[i]);
            if (t == null) {
                msg(s, "§cSpieler " + a[i] + " ist nicht online.");
                return;
            }
            ziel.add(t);
        }
        if (ziel.isEmpty()) {
            if (s instanceof Player p) {
                ziel.add(p);
            } else {
                msg(s, "§cSpieler angeben.");
                return;
            }
        }
        List<Integer> reihenfolge = new ArrayList<>();
        for (int i = 0; i < pz.ids().size(); i++) {
            reihenfolge.add(i);
        }
        Collections.shuffle(reihenfolge);
        int n = 0;
        for (int idx : reihenfolge) {
            Player t = ziel.get(n++ % ziel.size());
            gib(t, teil(pz, idx));
        }
        for (Player t : ziel) {
            msg(t, "§6Du hast Puzzleteile von §e" + pz.name() + " §6bekommen!");
        }
        msg(s, "§a" + pz.ids().size() + " Teile gemischt an " + ziel.size() + " Spieler verteilt.");
    }

    private void loesung(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        if (!(s instanceof Player p)) {
            msg(s, "§cNur im Spiel.");
            return;
        }
        for (int i = 0; i < pz.ids().size(); i++) {
            gib(p, teil(pz, i));
        }
        msg(s, "§aTeile sortiert erhalten (Zeile für Zeile, von oben links).");
    }

    private void pruefen(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        if (!(s instanceof Player p)) {
            msg(s, "§cNur im Spiel.");
            return;
        }
        Entity e = p.getTargetEntity(8);
        if (!(e instanceof ItemFrame start)) {
            msg(s, "§cSchau den Rahmen oben links an (max. 8 Blöcke).");
            return;
        }
        BlockFace f = start.getFacing();
        int[] rechts;
        int[] unten;
        switch (f) {
            case NORTH -> { rechts = new int[]{-1, 0, 0}; unten = new int[]{0, -1, 0}; }
            case SOUTH -> { rechts = new int[]{1, 0, 0}; unten = new int[]{0, -1, 0}; }
            case EAST -> { rechts = new int[]{0, 0, -1}; unten = new int[]{0, -1, 0}; }
            case WEST -> { rechts = new int[]{0, 0, 1}; unten = new int[]{0, -1, 0}; }
            case UP -> {
                // Boden: Bildoberkante liegt in Blickrichtung des Prüfenden
                BlockFace blick = horizontal(p.getFacing());
                unten = new int[]{-blick.getModX(), 0, -blick.getModZ()};
                BlockFace r = rechtsVon(blick);
                rechts = new int[]{r.getModX(), 0, r.getModZ()};
            }
            default -> {
                msg(s, "§cRahmen an der Decke werden nicht unterstützt.");
                return;
            }
        }
        Block b0 = start.getLocation().getBlock();
        int richtig = 0;
        int leer = 0;
        int gedreht = 0;
        List<String> falsch = new ArrayList<>();
        for (int y = 0; y < pz.hoehe(); y++) {
            for (int x = 0; x < pz.breite(); x++) {
                Block b = b0.getRelative(rechts[0] * x + unten[0] * y, rechts[1] * x + unten[1] * y, rechts[2] * x + unten[2] * y);
                ItemFrame fr = rahmen(b, f);
                Integer idx = fr == null ? null : index(fr.getItem(), pz);
                if (idx == null) {
                    leer++;
                } else if (idx == y * pz.breite() + x) {
                    if (fr.getRotation() == start.getRotation()) {
                        richtig++;
                    } else {
                        gedreht++;
                    }
                } else if (falsch.size() < 8) {
                    falsch.add("(" + (x + 1) + "|" + (y + 1) + ")");
                }
            }
        }
        int gesamt = pz.breite() * pz.hoehe();
        if (richtig == gesamt) {
            msg(s, "§a§l✔ Gelöst! §aAlle " + gesamt + " Teile liegen richtig.");
        } else {
            msg(s, "§e" + richtig + "§7/" + gesamt + " richtig, §c" + (gesamt - richtig - leer - gedreht) + " §7falsch, §6"
                    + gedreht + " §7gedreht, §8" + leer + " §7leer.");
            if (!falsch.isEmpty()) {
                msg(s, "§7Falsch u. a. (Spalte|Zeile): §f" + String.join(" ", falsch));
            }
        }
    }

    private void liste(CommandSender s) {
        if (puzzles.isEmpty()) {
            msg(s, "§7Keine Puzzles angelegt.");
            return;
        }
        for (Puzzle pz : puzzles.values()) {
            msg(s, "§e" + pz.name() + " §7– " + pz.breite() + "×" + pz.hoehe() + ", Bild " + pz.datei());
        }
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

    private void loeschen(CommandSender s, String[] a) {
        Puzzle pz = puzzle(s, a);
        if (pz == null) {
            return;
        }
        puzzles.remove(pz.name());
        for (int id : pz.ids()) {
            idIndex.remove(id);
            idPuzzle.remove(id);
        }
        speichern();
        msg(s, "§aPuzzle " + pz.name() + " gelöscht. §7(vorhandene Teile werden nach dem Neustart leer)");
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
        if (a.length == 2 && !sub.equals("erstellen") && !sub.equals("liste") && !sub.equals("bilder")) {
            return filter(new ArrayList<>(puzzles.keySet()), a[1]);
        }
        if (a.length == 3 && sub.equals("erstellen")) {
            String[] n = bilderOrdner.list();
            return n == null ? List.of() : filter(Arrays.asList(n), a[2]);
        }
        if (a.length >= 3 && sub.equals("geben")) {
            List<String> n = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(p -> n.add(p.getName()));
            return filter(n, a[a.length - 1]);
        }
        return List.of();
    }

    // ---------------------------------------------------------------- Hilfen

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

    private BufferedImage[] zerlegen(File f, int b, int h) throws IOException {
        BufferedImage src = ImageIO.read(f);
        if (src == null) {
            throw new IOException("kein unterstütztes Bildformat");
        }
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
        BufferedImage[] k = new BufferedImage[b * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < b; x++) {
                k[y * b + x] = gross.getSubimage(x * K, y * K, K, K);
            }
        }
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

    private void anhaengen(Puzzle pz) throws IOException {
        File f = bildDatei(pz.datei());
        if (f == null) {
            throw new IOException("Datei fehlt");
        }
        BufferedImage[] k = zerlegen(f, pz.breite(), pz.hoehe());
        for (int i = 0; i < pz.ids().size() && i < k.length; i++) {
            @SuppressWarnings("deprecation")
            MapView v = Bukkit.getMap(pz.ids().get(i));
            if (v != null) {
                vorbereiten(v, k[i]);
            }
        }
    }

    private void merken(Puzzle pz) {
        puzzles.put(pz.name(), pz);
        for (int i = 0; i < pz.ids().size(); i++) {
            idIndex.put(pz.ids().get(i), i);
            idPuzzle.put(pz.ids().get(i), pz.name());
        }
    }

    private ItemStack teil(Puzzle pz, int idx) {
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        MapMeta m = (MapMeta) it.getItemMeta();
        @SuppressWarnings("deprecation")
        MapView v = Bukkit.getMap(pz.ids().get(idx));
        m.setMapView(v);
        m.displayName(Component.text("Puzzleteil", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        it.setItemMeta(m);
        return it;
    }

    private Integer index(ItemStack it, Puzzle pz) {
        if (it == null || it.getType() != Material.FILLED_MAP || !(it.getItemMeta() instanceof MapMeta m) || !m.hasMapView()) {
            return null;
        }
        MapView v = m.getMapView();
        if (v == null || !pz.name().equals(idPuzzle.get(v.getId()))) {
            return null;
        }
        return idIndex.get(v.getId());
    }

    private static ItemFrame rahmen(Block b, BlockFace f) {
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.6, 0.6, 0.6)) {
            if (e instanceof ItemFrame fr && fr.getFacing() == f && fr.getLocation().getBlock().equals(b)) {
                return fr;
            }
        }
        return null;
    }

    private static BlockFace horizontal(BlockFace f) {
        return switch (f) {
            case NORTH, SOUTH, EAST, WEST -> f;
            default -> BlockFace.NORTH;
        };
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

    private static List<String> filter(List<String> l, String pre) {
        String p = pre.toLowerCase(Locale.ROOT);
        return l.stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }

    private static void msg(CommandSender s, String text) {
        s.sendMessage(LegacyComponentSerializer.legacySection().deserialize(text));
    }

    // ---------------------------------------------------------------- Speicher

    private void laden() {
        if (!datenDatei.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(datenDatei);
        ConfigurationSection sec = y.getConfigurationSection("puzzles");
        if (sec == null) {
            return;
        }
        for (String n : sec.getKeys(false)) {
            ConfigurationSection c = sec.getConfigurationSection(n);
            if (c == null) {
                continue;
            }
            merken(new Puzzle(n, c.getString("datei", ""), c.getInt("breite"), c.getInt("hoehe"), c.getIntegerList("ids")));
        }
    }

    private void speichern() {
        YamlConfiguration y = new YamlConfiguration();
        for (Puzzle pz : puzzles.values()) {
            String p = "puzzles." + pz.name() + ".";
            y.set(p + "datei", pz.datei());
            y.set(p + "breite", pz.breite());
            y.set(p + "hoehe", pz.hoehe());
            y.set(p + "ids", pz.ids());
        }
        try {
            y.save(datenDatei);
        } catch (IOException e) {
            getLogger().warning("puzzles.yml konnte nicht gespeichert werden: " + e.getMessage());
        }
    }
}
