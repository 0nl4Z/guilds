package pl.gildie;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class GildiePlugin extends JavaPlugin implements Listener {
    private final Map<String, Gildia> gildie = new LinkedHashMap<>();
    private final Map<UUID, String> nalezy = new ConcurrentHashMap<>(); // czytane tez z watku czatu
    private final Map<UUID, String> zaproszenia = new LinkedHashMap<>();
    private final Map<UUID, String> nicki = new LinkedHashMap<>();
    private Konta konta;
    private File plik;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        konta = new Konta(this);
        plik = new File(getDataFolder(), "gildie.yml");
        wczytaj();
        getServer().getPluginManager().registerEvents(this, this);
    }

    // ---------- Zapis ----------

    private void wczytaj() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(plik);
        ConfigurationSection n = y.getConfigurationSection("nicki");
        if (n != null) n.getKeys(false).forEach(k -> nicki.put(UUID.fromString(k), n.getString(k, "?")));
        ConfigurationSection s = y.getConfigurationSection("gildie");
        if (s == null) return;
        for (String tag : s.getKeys(false)) {
            ConfigurationSection c = s.getConfigurationSection(tag);
            Gildia g = new Gildia(tag, c.getString("nazwa", tag), UUID.fromString(c.getString("lider", "")));
            c.getStringList("czlonkowie").forEach(u -> g.czlonkowie.add(UUID.fromString(u)));
            c.getStringList("oficerowie").forEach(u -> g.oficerowie.add(UUID.fromString(u)));
            g.id = c.getString("id", g.id);
            g.bank = c.getLong("bank", 0);
            g.ogien = c.getBoolean("ogien", false);
            g.dom = c.getString("dom", null);
            gildie.put(tag, g);
            g.czlonkowie.forEach(u -> nalezy.put(u, tag));
        }
    }

    /** Zapis po kazdej zmianie - gildie zmieniaja sie rzadko. */
    private void zapisz() {
        YamlConfiguration y = new YamlConfiguration();
        nicki.forEach((id, nick) -> y.set("nicki." + id, nick));
        for (Gildia g : gildie.values()) {
            String s = "gildie." + g.tag + ".";
            y.set(s + "id", g.id);
            y.set(s + "nazwa", g.nazwa);
            y.set(s + "lider", g.lider.toString());
            y.set(s + "czlonkowie", g.czlonkowie.stream().map(UUID::toString).toList());
            y.set(s + "oficerowie", g.oficerowie.stream().map(UUID::toString).toList());
            y.set(s + "bank", g.bank);
            y.set(s + "ogien", g.ogien);
            y.set(s + "dom", g.dom);
        }
        try {
            File tmp = new File(plik.getPath() + ".tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), plik.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Nie mozna zapisac gildie.yml", e);
        }
    }

    // ---------- Dla innych pluginow (Dzialki) ----------

    /** Staly identyfikator gildii gracza albo null. */
    public String idGildii(UUID gracz) {
        Gildia g = gildia(gracz);
        return g == null ? null : g.id;
    }

    public String tagGildii(String id) {
        return gildie.values().stream().filter(g -> g.id.equals(id)).map(g -> g.tag).findFirst().orElse(null);
    }

    // ---------- Pomocnicze ----------

    private Gildia gildia(UUID id) {
        String tag = nalezy.get(id);
        return tag == null ? null : gildie.get(tag);
    }

    private static void napisz(CommandSender s, String t) {
        s.sendMessage(Component.text(t, NamedTextColor.GOLD));
    }

    private void oglos(Gildia g, String t) {
        for (UUID id : g.czlonkowie) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) napisz(p, "[" + g.tag + "] " + t);
        }
    }

    private String nick(UUID id) {
        return nicki.getOrDefault(id, "?");
    }

    private void dolacz(Gildia g, Player p) {
        g.czlonkowie.add(p.getUniqueId());
        nalezy.put(p.getUniqueId(), g.tag);
        nicki.put(p.getUniqueId(), p.getName());
    }

    private void usunCzlonka(Gildia g, UUID id) {
        g.czlonkowie.remove(id);
        g.oficerowie.remove(id);
        nalezy.remove(id);
    }

    private UUID czlonek(Gildia g, String nick) {
        return g.czlonkowie.stream().filter(u -> nick(u).equalsIgnoreCase(nick)).findFirst().orElse(null);
    }

    /** "500", "10k", "2m"; -1 gdy blednie. */
    private static long kwota(String s) {
        if (!s.matches("\\d{1,9}[kKmM]?")) return -1;
        char c = Character.toLowerCase(s.charAt(s.length() - 1));
        long mnoznik = c == 'k' ? 1_000 : c == 'm' ? 1_000_000 : 1;
        long n = Long.parseLong(mnoznik > 1 ? s.substring(0, s.length() - 1) : s);
        return n > 0 && n * mnoznik <= 1_000_000_000_000L ? n * mnoznik : -1;
    }

    // ---------- Komendy ----------

    @Override
    public boolean onCommand(CommandSender nadawca, Command komenda, String label, String[] args) {
        if (!(nadawca instanceof Player p)) {
            napisz(nadawca, "Tylko dla graczy.");
            return true;
        }
        UUID id = p.getUniqueId();
        Gildia g = gildia(id);
        String co = args.length == 0 ? "pomoc" : args[0].toLowerCase();
        String arg = args.length > 1 ? args[1] : "";

        switch (co) {
            case "zaloz" -> zaloz(p, args);
            case "dolacz" -> {
                String tag = zaproszenia.get(id);
                Gildia cel = tag == null ? null : gildie.get(tag);
                if (g != null) napisz(p, "Masz już gildię.");
                else if (cel == null || !cel.tag.equalsIgnoreCase(arg)) napisz(p, "Nie masz zaproszenia od tej gildii.");
                else if (cel.czlonkowie.size() >= getConfig().getInt("limit-czlonkow", 15)) napisz(p, "Gildia jest pełna.");
                else {
                    zaproszenia.remove(id);
                    dolacz(cel, p);
                    zapisz();
                    oglos(cel, p.getName() + " dołącza do gildii!");
                }
            }
            case "topka" -> {
                napisz(p, "Najbogatsze gildie:");
                List<Gildia> top = gildie.values().stream()
                        .sorted(Comparator.comparingLong((Gildia x) -> x.bank).reversed()).limit(10).toList();
                for (int i = 0; i < top.size(); i++) {
                    Gildia x = top.get(i);
                    napisz(p, (i + 1) + ". [" + x.tag + "] " + x.nazwa + " - " + x.bank + "$, członków: " + x.czlonkowie.size());
                }
            }
            case "info" -> {
                Gildia x = arg.isEmpty() ? g : gildie.values().stream()
                        .filter(k -> k.tag.equalsIgnoreCase(arg)).findFirst().orElse(null);
                if (x == null) napisz(p, "Nie ma takiej gildii.");
                else {
                    napisz(p, "[" + x.tag + "] " + x.nazwa + " | bank: " + x.bank + "$");
                    napisz(p, "Lider: " + nick(x.lider));
                    napisz(p, "Oficerowie: " + String.join(", ", x.oficerowie.stream().map(this::nick).toList()));
                    napisz(p, "Członkowie (" + x.czlonkowie.size() + "): "
                            + String.join(", ", x.czlonkowie.stream().map(this::nick).toList()));
                }
            }
            case "pomoc" -> {
                napisz(p, "/g zaloz <TAG> <nazwa> | dolacz <TAG> | info [TAG] | topka");
                napisz(p, "/g zapros|wyrzuc <gracz> | awansuj|degraduj <gracz> | oddaj <gracz>");
                napisz(p, "/g wplac|wyplac <kwota> | dom | ustawdom | ogien | c <wiadomość>");
                napisz(p, "/g opusc | rozwiaz");
            }
            default -> {
                if (g == null) napisz(p, "Nie masz gildii. /g zaloz <TAG> <nazwa>");
                else zCzlonkostwem(p, g, co, args);
            }
        }
        return true;
    }

    private void zaloz(Player p, String[] args) {
        if (gildia(p.getUniqueId()) != null) {
            napisz(p, "Masz już gildię.");
            return;
        }
        if (args.length < 3) {
            napisz(p, "/g zaloz <TAG> <nazwa>");
            return;
        }
        String tag = args[1].toUpperCase();
        String nazwa = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        if (!tag.matches("[A-Z0-9]{2,5}") || !nazwa.matches("[\\p{L}0-9 ]{3,20}")) {
            napisz(p, "TAG: 2-5 liter/cyfr. Nazwa: 3-20 znaków.");
            return;
        }
        if (gildie.containsKey(tag) || gildie.values().stream().anyMatch(g -> g.nazwa.equalsIgnoreCase(nazwa))) {
            napisz(p, "Ten TAG lub nazwa są zajęte.");
            return;
        }
        long koszt = getConfig().getLong("koszt-zalozenia", 5000);
        if (koszt > 0 && !konta.pobierz(p.getUniqueId(), koszt)) {
            napisz(p, "Potrzebujesz " + koszt + "$.");
            return;
        }
        Gildia g = new Gildia(tag, nazwa, p.getUniqueId());
        gildie.put(tag, g);
        dolacz(g, p);
        zapisz();
        Bukkit.broadcast(Component.text(p.getName() + " zakłada gildię [" + tag + "] " + nazwa + "!", NamedTextColor.GOLD));
    }

    private void zCzlonkostwem(Player p, Gildia g, String co, String[] args) {
        UUID id = p.getUniqueId();
        String arg = args.length > 1 ? args[1] : "";
        boolean lider = g.lider.equals(id);
        switch (co) {
            case "c" -> {
                if (args.length < 2) napisz(p, "/g c <wiadomość>");
                else oglos(g, p.getName() + ": " + String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            case "zapros" -> {
                Player cel = Bukkit.getPlayerExact(arg);
                if (!g.zarzadza(id)) napisz(p, "Tylko lider i oficerowie.");
                else if (cel == null || gildia(cel.getUniqueId()) != null) napisz(p, "Gracz offline lub ma już gildię.");
                else {
                    zaproszenia.put(cel.getUniqueId(), g.tag);
                    napisz(cel, "Zaproszenie do [" + g.tag + "] " + g.nazwa + ". Wpisz /g dolacz " + g.tag);
                    napisz(p, "Zaproszono " + cel.getName() + ".");
                }
            }
            case "wyrzuc" -> {
                UUID cel = czlonek(g, arg);
                // oficer moze wyrzucic tylko zwyklego czlonka
                if (cel == null || cel.equals(id) || cel.equals(g.lider)
                        || !(lider || (g.zarzadza(id) && !g.oficerowie.contains(cel)))) {
                    napisz(p, "Nie możesz wyrzucić tej osoby.");
                } else {
                    oglos(g, nick(cel) + " wylatuje z gildii.");
                    usunCzlonka(g, cel);
                    zapisz();
                }
            }
            case "awansuj", "degraduj", "oddaj" -> {
                UUID cel = czlonek(g, arg);
                if (!lider || cel == null || cel.equals(id)) {
                    napisz(p, "Tylko lider może to zrobić innemu członkowi.");
                    return;
                }
                if (co.equals("awansuj")) g.oficerowie.add(cel);
                else if (co.equals("degraduj")) g.oficerowie.remove(cel);
                else {
                    g.lider = cel;
                    g.oficerowie.remove(cel);
                    g.oficerowie.add(id);
                }
                zapisz();
                oglos(g, nick(cel) + (co.equals("awansuj") ? " zostaje oficerem."
                        : co.equals("degraduj") ? " nie jest już oficerem." : " zostaje liderem."));
            }
            case "wplac" -> {
                long ile = kwota(arg);
                if (ile < 0 || !konta.pobierz(id, ile)) napisz(p, "Zła kwota lub za mało kasy.");
                else {
                    g.bank += ile;
                    zapisz();
                    oglos(g, p.getName() + " wpłaca " + ile + "$ (bank: " + g.bank + "$)");
                }
            }
            case "wyplac" -> {
                long ile = kwota(arg);
                if (!lider) napisz(p, "Tylko lider może wypłacać.");
                else if (ile < 0 || ile > g.bank || !konta.dodaj(id, ile)) napisz(p, "Nie można wypłacić tej kwoty.");
                else {
                    g.bank -= ile;
                    zapisz();
                    oglos(g, p.getName() + " wypłaca " + ile + "$ (bank: " + g.bank + "$)");
                }
            }
            case "ustawdom" -> {
                if (!g.zarzadza(id)) napisz(p, "Tylko lider i oficerowie.");
                else {
                    Location l = p.getLocation();
                    g.dom = l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ()
                            + ";" + l.getYaw() + ";" + l.getPitch();
                    zapisz();
                    oglos(g, "Ustawiono nowy dom gildii.");
                }
            }
            case "dom" -> teleport(p, g);
            case "ogien" -> {
                if (!lider) napisz(p, "Tylko lider.");
                else {
                    g.ogien = !g.ogien;
                    zapisz();
                    oglos(g, "Ogień w drużynie: " + (g.ogien ? "włączony" : "wyłączony"));
                }
            }
            case "opusc" -> {
                if (lider) napisz(p, "Lider musi najpierw /g oddaj <gracz> albo /g rozwiaz.");
                else {
                    oglos(g, p.getName() + " opuszcza gildię.");
                    usunCzlonka(g, id);
                    zapisz();
                }
            }
            case "rozwiaz" -> {
                if (!lider) napisz(p, "Tylko lider.");
                else if (!arg.equalsIgnoreCase("potwierdz")) napisz(p, "Na pewno? Wpisz /g rozwiaz potwierdz");
                else if (g.bank > 0 && !konta.dodaj(id, g.bank)) napisz(p, "Nie da się zwrócić banku, spróbuj później.");
                else {
                    oglos(g, "Gildia została rozwiązana.");
                    g.czlonkowie.forEach(nalezy::remove);
                    zaproszenia.values().removeIf(g.tag::equals);
                    gildie.remove(g.tag);
                    zapisz();
                }
            }
            default -> napisz(p, "Nieznana komenda. /g pomoc");
        }
    }

    private void teleport(Player p, Gildia g) {
        String[] c = g.dom == null ? null : g.dom.split(";");
        World w = c == null ? null : Bukkit.getWorld(c[0]);
        if (w == null) {
            napisz(p, "Gildia nie ma domu.");
            return;
        }
        Location cel = new Location(w, Double.parseDouble(c[1]), Double.parseDouble(c[2]), Double.parseDouble(c[3]),
                Float.parseFloat(c[4]), Float.parseFloat(c[5]));
        Location start = p.getLocation();
        double zdrowie = p.getHealth();
        napisz(p, "Teleport za 3 sekundy, nie ruszaj się.");
        getServer().getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline() || !g.czlonkowie.contains(p.getUniqueId())) return;
            if (!p.getWorld().equals(start.getWorld()) || p.getLocation().distanceSquared(start) > 0.5
                    || p.getHealth() < zdrowie) {
                napisz(p, "Teleport przerwany.");
            } else {
                p.teleport(cel);
            }
        }, 60L);
    }

    // ---------- Zdarzenia ----------

    @EventHandler(ignoreCancelled = true)
    public void ogien(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player ofiara)) return;
        Player atakujacy = e.getDamager() instanceof Player a ? a
                : e.getDamager() instanceof Projectile s && s.getShooter() instanceof Player a ? a : null;
        if (atakujacy == null || atakujacy.equals(ofiara)) return;
        Gildia g = gildia(ofiara.getUniqueId());
        if (g != null && !g.ogien && g.czlonkowie.contains(atakujacy.getUniqueId())) e.setCancelled(true);
    }

    /** Dokleja TAG gildii przed format czatu innego pluginu (np. Rangi). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void czat(AsyncChatEvent e) {
        String tag = nalezy.get(e.getPlayer().getUniqueId());
        if (tag == null) return;
        ChatRenderer poprzedni = e.renderer();
        e.renderer((gracz, nazwa, wiadomosc, widz) -> Component.text("[" + tag + "] ", NamedTextColor.DARK_AQUA)
                .append(poprzedni.render(gracz, nazwa, wiadomosc, widz)));
    }
}
