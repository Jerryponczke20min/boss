package pl.bosy.sakura;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;
import org.bukkit.util.Vector;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BosySakura extends JavaPlugin implements Listener {

    static class DropMenu implements InventoryHolder {
        final int top; Inventory inv;
        DropMenu(int top) { this.top = top; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final Random random = new Random();
    private final Map<UUID, Double> damage = new HashMap<>();
    private final Map<UUID, Scoreboard> oldBoards = new HashMap<>(), ourBoards = new HashMap<>();
    private final Set<BukkitTask> tasks = new HashSet<>();

    private Husk hitbox;
    private Model model;
    private BossBar bar;
    private Location core;
    private double hp;
    private boolean cutscene;
    private int ticks;
    private String lastTrigger = "";
    private BukkitTask delayed;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::checkHours, 20, 20);
        Bukkit.getScheduler().runTaskTimer(this, this::boards, 20, 20);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 2, 2);
    }

    @Override
    public void onDisable() { cleanup(); }

    private static Component text(String s) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(s);
    }
    private void msg(CommandSender s, String m) { s.sendMessage(text("&8[&dSakura&8] &7" + m)); }
    private void broadcast(String m) { Bukkit.getOnlinePlayers().forEach(p -> msg(p, m)); }

    // ---------- lokacje ----------
    private void setLoc(String path, Location l) {
        getConfig().set(path, l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ());
        saveConfig();
    }

    private Location getLoc(String path) {
        String s = getConfig().getString(path);
        if (s == null) return null;
        String[] t = s.split(";");
        World w = Bukkit.getWorld(t[0]);
        return w == null ? null : new Location(w, Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]));
    }

    private double radius() { return getConfig().getDouble("promien-areny", 30); }

    private List<Player> nearby() {
        Location s = getLoc("spawn");
        if (s == null) return List.of();
        List<Player> list = new ArrayList<>();
        for (Player p : s.getWorld().getPlayers()) {
            double dx = p.getLocation().getX() - s.getX(), dz = p.getLocation().getZ() - s.getZ();
            if (dx * dx + dz * dz <= radius() * radius()) list.add(p);
        }
        return list;
    }

    private List<Player> targets() {
        return nearby().stream().filter(p -> !p.isDead()
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)).toList();
    }

    private void chunks(boolean keep) {
        Location s = getLoc("spawn");
        if (s == null) return;
        int cx = s.getBlockX() >> 4, cz = s.getBlockZ() >> 4;
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++) {
                if (keep) s.getWorld().addPluginChunkTicket(cx + x, cz + z, this);
                else s.getWorld().removePluginChunkTicket(cx + x, cz + z, this);
            }
    }

    // ---------- godziny ----------
    private void checkHours() {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of(getConfig().getString("strefa-czasowa", "Europe/Warsaw")));
        String hm = now.format(DateTimeFormatter.ofPattern("HH:mm"));
        String key = now.toLocalDate() + " " + hm;
        if (!key.equals(lastTrigger) && getConfig().getStringList("godziny").contains(hm)) {
            lastTrigger = key;
            startCutscene();
        }
    }

    // ---------- cutscenka ----------
    private void later(BukkitRunnable r, long delay, long period) { tasks.add(r.runTaskTimer(this, delay, period)); }

    private boolean startCutscene() {
        Location s = getLoc("spawn");
        if (s == null || cutscene || hitbox != null) return false;
        cutscene = true;
        chunks(true);
        broadcast("&d&lSakura Boss &7budzi się...");

        Location ground = s.clone().add(0, 0.3, 0);
        Location roof = getLoc("dach");
        if (roof == null) roof = s.clone().add(0, 15, 0);
        List<Location> pillars = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            Location f = getLoc("filar." + i);
            if (f != null) pillars.add(f);
        }
        int beam = Math.max(10, getConfig().getInt("cutscenka.promien-w-gore", 50));
        int arms = Math.max(10, getConfig().getInt("cutscenka.po-dachu", 50));
        int down = Math.max(10, getConfig().getInt("cutscenka.po-filarach", 40));
        int back = Math.max(10, getConfig().getInt("cutscenka.po-ziemi", 50));
        final Location top = roof;

        // 1. promien w gore
        trail(new Location[]{ground, top}, 0, beam);
        List<Location[]> a = new ArrayList<>(), b = new ArrayList<>(), c = new ArrayList<>();
        for (Location f : pillars) {
            Location foot = new Location(f.getWorld(), f.getX(), ground.getY(), f.getZ());
            a.add(new Location[]{top, f});       // 2. po dachu na filary
            b.add(new Location[]{f, foot});      // 3. w dol
            c.add(new Location[]{foot, ground}); // 4. po ziemi na srodek
        }
        for (Location[] l : a) trail(l, beam, arms);
        for (Location[] l : b) trail(l, beam + arms, down);
        for (Location[] l : c) trail(l, beam + arms + down, back);

        int flashAt = beam + arms + down + back;
        // 5. blysk i wyjscie z ziemi
        later(new BukkitRunnable() {
            int t = 0;
            Model rising;
            @Override public void run() {
                World w = ground.getWorld();
                if (t == 0) {
                    w.spawnParticle(Particle.FLASH, ground.clone().add(0, 2, 0), 30, 2, 2, 2, 0, null, true);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, ground, 3, 1, 0.5, 1, 0, null, true);
                    w.playSound(ground, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 3, 1.4f);
                    rising = new Model(ground.clone().subtract(0, 4.5, 0));
                    model = rising;
                }
                rising.move(ground.clone().subtract(0, 4.5 - 4.5 * Math.min(1, t / 60.0), 0));
                w.spawnParticle(Particle.BLOCK, ground, 25, 1.2, 0.2, 1.2, Material.DIRT.createBlockData());
                w.spawnParticle(Particle.CHERRY_LEAVES, ground.clone().add(0, 2, 0), 30, 2, 2, 2, 0, null, true);
                if (++t > 70) { cancel(); spawnBoss(ground); }
            }
        }, flashAt, 1);
        return true;
    }

    /** Swietlny promien rysujacy sie od a do b. */
    private void trail(Location[] line, int delay, int duration) {
        Location from = line[0], to = line[1];
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                double progress = Math.min(1.0, ++t / (double) duration);
                Vector dir = to.toVector().subtract(from.toVector());
                double len = dir.length() * progress;
                if (dir.lengthSquared() > 0) dir.normalize();
                for (double d = 0; d <= len; d += 0.6)
                    dust(from.clone().add(dir.clone().multiply(d)), Color.fromRGB(255, 80, 220), 2f, 1, 0.08);
                Location head = from.clone().add(dir.clone().multiply(len));
                head.getWorld().spawnParticle(Particle.END_ROD, head, 6, 0.2, 0.2, 0.2, 0.02, null, true);
                if (t % 10 == 1) head.getWorld().playSound(head, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 1.6f);
                if (t >= duration) cancel();
            }
        }, delay, 1);
    }

    private void dust(Location l, Color c, float size, int count, double spread) {
        l.getWorld().spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0,
                new Particle.DustOptions(c, size), true);
    }

    // ---------- boss ----------
    private void spawnBoss(Location at) {
        cutscene = false;
        hp = getConfig().getDouble("hp", 20000);
        damage.clear();
        ticks = 0;
        core = at.clone();
        hitbox = at.getWorld().spawn(at, Husk.class, h -> {
            h.setAdult();
            h.setAI(false);
            h.setSilent(true);
            h.setInvisible(true);
            h.setPersistent(false);
            h.setRemoveWhenFarAway(false);
            h.getEquipment().clear();
            h.setCanPickupItems(false);
            h.getAttribute(Attribute.SCALE).setBaseValue(2.0);
        });
        bar = Bukkit.createBossBar("", BarColor.PINK, BarStyle.SOLID);
        updateBar();
        broadcast("&d&l✿ Sakura Boss &fpojawił się! ✿");
    }

    private void updateBar() {
        if (bar == null) return;
        double max = getConfig().getDouble("hp", 20000);
        bar.setTitle("§d§l✿ Sakura Boss ✿ §f" + (int) Math.ceil(hp) + "/" + (int) max);
        bar.setProgress(Math.max(0, Math.min(1, hp / max)));
    }

    private void cleanup() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        if (hitbox != null) hitbox.remove();
        if (model != null) model.remove();
        if (bar != null) bar.removeAll();
        hitbox = null; model = null; bar = null; cutscene = false;
        chunks(false);
        new ArrayList<>(oldBoards.keySet()).forEach(this::restoreBoard);
    }

    private void tick() {
        if (hitbox == null) return;
        if (!hitbox.isValid()) { cleanup(); return; }
        ticks += 2;
        Location spawn = getLoc("spawn");
        if (spawn == null) { cleanup(); return; }
        List<Player> near = nearby();
        for (Player p : new ArrayList<>(bar.getPlayers())) if (!near.contains(p)) bar.removePlayer(p);
        near.forEach(bar::addPlayer);

        Player target = targets().stream()
                .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(core))).orElse(null);
        if (target != null) {
            Vector d = target.getLocation().toVector().subtract(core.toVector()).setY(0);
            double dist = d.length();
            if (dist > 0.1) core.setYaw((float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())));
            if (dist > 3.5) {
                Location next = core.clone().add(d.normalize().multiply(0.18));
                if (next.distanceSquared(spawn) < radius() * radius() * 0.5) core = next;
            } else if (ticks % 30 == 0) hurt(target, 8);
        }
        Location visual = core.clone().add(0, Math.sin(ticks / 15.0) * 0.25, 0);
        model.move(visual);
        hitbox.teleport(visual);

        // pierscien i platki wokol bossa
        for (int i = 0; i < 6; i++) {
            double ang = ticks / 10.0 + i * 0.18;
            dust(visual.clone().add(Math.cos(ang) * 2.8, 1.8 + Math.sin(ang) * 0.4, Math.sin(ang) * 2.8),
                    Color.fromRGB(255, 130, 230), 1.4f, 1, 0);
        }
        visual.getWorld().spawnParticle(Particle.CHERRY_LEAVES, visual.clone().add(0, 3, 0), 3, 2.5, 1.5, 2.5);

        boolean rage = hp < getConfig().getDouble("hp", 20000) / 2;
        if (!targets().isEmpty() && ticks % (rage ? 100 : 160) == 0) skill(random.nextInt(5));
    }

    private void hurt(Player p, double dmg) {
        p.damage(dmg * getConfig().getDouble("mnoznik-obrazen", 1.0));
    }

    // ---------- umiejetnosci ----------
    private void skill(int nr) {
        Location c = core.clone();
        World w = c.getWorld();
        String[] names = {"Tsunami Liści", "Wir Płatków", "Korzenie Sakury", "Deszcz Kwiatów", "Kula Sakury"};
        nearby().forEach(p -> p.sendActionBar(text("&d&lSakura Boss: &f" + names[nr])));
        w.playSound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 2, 1.3f);
        switch (nr) {
            case 0 -> later(new BukkitRunnable() { // fala, przeskocz ja
                double r = 1;
                final Set<UUID> hit = new HashSet<>();
                @Override public void run() {
                    r += 0.7;
                    for (double a = 0; a < Math.PI * 2; a += 0.6 / r) {
                        Location l = c.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r);
                        w.spawnParticle(Particle.CHERRY_LEAVES, l, 3, 0.2, 0.8, 0.2);
                        dust(l, Color.fromRGB(255, 120, 200), 1.8f, 1, 0.1);
                    }
                    for (Player p : targets()) {
                        double dist = Math.hypot(p.getLocation().getX() - c.getX(), p.getLocation().getZ() - c.getZ());
                        if (Math.abs(dist - r) < 1 && p.getLocation().getY() < c.getY() + 0.8 && hit.add(p.getUniqueId())) {
                            hurt(p, 10);
                            p.setVelocity(p.getLocation().toVector().subtract(c.toVector()).setY(0)
                                    .normalize().multiply(1.4).setY(0.6));
                        }
                    }
                    if (r > 20) cancel();
                }
            }, 20, 2);
            case 1 -> later(new BukkitRunnable() { // przyciaga i wybucha
                int t = 0;
                @Override public void run() {
                    t += 2;
                    for (int i = 0; i < 20; i++) {
                        double a = t / 6.0 + i * 0.6, r = 9 - i * 0.4;
                        dust(c.clone().add(Math.cos(a) * r, i * 0.2, Math.sin(a) * r),
                                Color.fromRGB(255, 90, 210), 1.6f, 1, 0);
                    }
                    for (Player p : targets()) {
                        double dist = p.getLocation().distance(c);
                        if (dist < 14 && dist > 2)
                            p.setVelocity(p.getVelocity().add(c.toVector().subtract(p.getLocation().toVector())
                                    .normalize().multiply(0.12)));
                    }
                    if (t >= 60) {
                        w.spawnParticle(Particle.EXPLOSION_EMITTER, c.clone().add(0, 1, 0), 2);
                        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 2, 1);
                        for (Player p : targets()) if (p.getLocation().distance(c) < 5) hurt(p, 14);
                        cancel();
                    }
                }
            }, 0, 2);
            case 2 -> targets().forEach(p -> zone(p.getLocation(), 2, 25, l -> {
                for (double y = 0; y < 3; y += 0.3) dust(l.clone().add(0, y, 0), Color.fromRGB(110, 40, 60), 2f, 4, 0.4);
            }, 8, new Vector(0, 1.1, 0)));
            case 3 -> {
                for (int i = 0; i < 14; i++) {
                    Location l = c.clone().add(random.nextDouble(-12, 12), 0, random.nextDouble(-12, 12));
                    zone(l, 2.5, 25 + i * 3, x -> {
                        for (double y = 0; y < 8; y += 0.5) w.spawnParticle(Particle.CHERRY_LEAVES, x.clone().add(0, y, 0), 3, 0.3, 0.2, 0.3);
                        w.spawnParticle(Particle.EXPLOSION, x, 1);
                    }, 9, null);
                }
            }
            default -> targets().forEach(p -> later(new BukkitRunnable() { // samonaprowadzajaca kula
                final Location orb = c.clone().add(0, 2.5, 0);
                int t = 0;
                @Override public void run() {
                    if (!p.isOnline() || p.isDead() || !p.getWorld().equals(w) || ++t > 70) { cancel(); return; }
                    Vector d = p.getLocation().add(0, 1, 0).toVector().subtract(orb.toVector());
                    if (d.length() < 1.2) { hurt(p, 11); w.spawnParticle(Particle.EXPLOSION, orb, 1); cancel(); return; }
                    orb.add(d.normalize().multiply(0.45));
                    dust(orb, Color.fromRGB(255, 60, 220), 2.5f, 12, 0.2);
                }
            }, 15, 1));
        }
    }

    /** Ostrzezenie na ziemi, potem uderzenie. */
    private void zone(Location l, double r, int delay, java.util.function.Consumer<Location> effect, double dmg, Vector push) {
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t += 4;
                if (t < delay) {
                    for (double a = 0; a < Math.PI * 2; a += 0.35)
                        dust(l.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), Color.RED, 1.2f, 1, 0);
                    return;
                }
                effect.accept(l);
                for (Player p : targets())
                    if (Math.hypot(p.getLocation().getX() - l.getX(), p.getLocation().getZ() - l.getZ()) <= r && Math.abs(p.getLocation().getY() - l.getY()) < 3) {
                        hurt(p, dmg);
                        if (push != null) p.setVelocity(push.clone());
                    }
                cancel();
            }
        }, 0, 4);
    }

    // ---------- obrazenia i smierc ----------
    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (hitbox == null || !e.getEntity().equals(hitbox)) return;
        Player p = null;
        if (e instanceof EntityDamageByEntityEvent by) {
            if (by.getDamager() instanceof Player x) p = x;
            else if (by.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player x) p = x;
        }
        if (p == null) { e.setCancelled(true); return; }
        double dealt = Math.min(hp, e.getFinalDamage());
        e.setDamage(0); // wlasne HP, bo Minecraft ogranicza zdrowie mobow
        hp -= dealt;
        damage.merge(p.getUniqueId(), dealt, Double::sum);
        updateBar();
        if (hp <= 0) Bukkit.getScheduler().runTask(this, this::die);
    }

    private List<Map.Entry<UUID, Double>> ranking() {
        return damage.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed()).toList();
    }

    private String name(UUID id) { return Objects.toString(Bukkit.getOfflinePlayer(id).getName(), "?"); }

    private void die() {
        if (hitbox == null) return;
        Location at = core.clone();
        at.getWorld().spawnParticle(Particle.FLASH, at.clone().add(0, 2, 0), 20, 1, 1, 1, 0, null, true);
        at.getWorld().spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0, 2, 0), 500, 3, 2, 3, 0, null, true);
        at.getWorld().playSound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 3, 1);
        broadcast("&d&lSakura Boss pokonany!");
        List<Map.Entry<UUID, Double>> top = ranking();
        for (int i = 0; i < Math.min(3, top.size()); i++) {
            UUID id = top.get(i).getKey();
            broadcast("&fTOP " + (i + 1) + ": &d" + name(id) + " &7- " + top.get(i).getValue().intValue() + " dmg");
            Player p = Bukkit.getPlayer(id);
            for (ItemStack item : drops(i + 1)) {
                if (p == null) { at.getWorld().dropItemNaturally(at, item); continue; }
                p.getInventory().addItem(item).values()
                        .forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
            }
        }
        cleanup();
    }

    private List<ItemStack> drops(int top) {
        List<ItemStack> list = new ArrayList<>();
        for (Object o : getConfig().getList("drop.top" + top, List.of()))
            if (o instanceof ItemStack i) list.add(i.clone());
        return list;
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof DropMenu m)) return;
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack i : e.getInventory().getContents())
            if (i != null && !i.getType().isAir()) items.add(i.clone());
        getConfig().set("drop.top" + m.top, items);
        saveConfig();
        msg(e.getPlayer(), "Zapisano drop dla TOP " + m.top + ".");
    }

    // ---------- topka na scoreboardzie ----------
    private void boards() {
        List<Player> near = hitbox == null ? List.of() : nearby();
        for (UUID id : new ArrayList<>(oldBoards.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !near.contains(p)) restoreBoard(id);
        }
        List<Map.Entry<UUID, Double>> top = ranking();
        for (Player p : near) {
            UUID id = p.getUniqueId();
            oldBoards.putIfAbsent(id, p.getScoreboard());
            Scoreboard board = ourBoards.computeIfAbsent(id, x -> Bukkit.getScoreboardManager().getNewScoreboard());
            Objective old = board.getObjective("sakura");
            if (old != null) old.unregister();
            Objective o = board.registerNewObjective("sakura", Criteria.DUMMY, text("&d&l✿ TOPKA BOSSA ✿"));
            o.numberFormat(NumberFormat.blank());
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            int line = 10;
            for (int i = 0; i < Math.min(5, top.size()); i++)
                o.getScore("§d" + (i + 1) + ". §f" + name(top.get(i).getKey()) + " §7" + top.get(i).getValue().intValue())
                        .setScore(line--);
            o.getScore("§r ").setScore(line--);
            o.getScore("§7Twoje dmg: §d" + damage.getOrDefault(id, 0.0).intValue()).setScore(line);
            if (p.getScoreboard() != board) p.setScoreboard(board);
        }
    }

    private void restoreBoard(UUID id) {
        Scoreboard old = oldBoards.remove(id);
        ourBoards.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p != null && old != null) p.setScoreboard(old);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        restoreBoard(e.getPlayer().getUniqueId());
        if (bar != null) bar.removePlayer(e.getPlayer());
    }

    // ---------- komendy ----------
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String sub = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        Player p = s instanceof Player x ? x : null;
        switch (sub) {
            case "ustaw" -> { if (p != null) { setLoc("spawn", p.getLocation()); msg(s, "Ustawiono spawn bossa."); } }
            case "dach", "filar" -> {
                if (p == null) break;
                Block b = p.getTargetBlockExact(100);
                if (b == null) { msg(s, "Patrz na blok (do 100 kratek)."); break; }
                String path = "dach";
                if (sub.equals("filar")) {
                    if (a.length < 2 || !a[1].matches("[1-4]")) { msg(s, "/boss filar <1-4>"); break; }
                    path = "filar." + a[1];
                }
                setLoc(path, b.getLocation().add(0.5, -0.5, 0.5));
                msg(s, "Zapisano: " + path);
            }
            case "spawn" -> spawnCommand(s, a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "now");
            case "usun" -> {
                if (delayed != null) delayed.cancel();
                cleanup();
                msg(s, "Usunięto bossa i anulowano odliczanie.");
            }
            case "godzina" -> {
                List<String> hours = new ArrayList<>(getConfig().getStringList("godziny"));
                if (a.length == 3 && a[2].matches("([01]?\\d|2[0-3])(:[0-5]\\d)?")) {
                    String[] t = a[2].split(":");
                    String hm = String.format("%02d:%s", Integer.parseInt(t[0]), t.length > 1 ? t[1] : "00");
                    if (a[1].equalsIgnoreCase("dodaj") && !hours.contains(hm)) hours.add(hm);
                    if (a[1].equalsIgnoreCase("usun")) hours.remove(hm);
                    Collections.sort(hours);
                    getConfig().set("godziny", hours);
                    saveConfig();
                }
                msg(s, "Godziny: " + (hours.isEmpty() ? "brak" : String.join(", ", hours)));
            }
            case "drop" -> {
                if (p == null || a.length < 2 || !a[1].matches("[1-3]")) { msg(s, "/boss drop <1|2|3>"); break; }
                DropMenu m = new DropMenu(Integer.parseInt(a[1]));
                m.inv = Bukkit.createInventory(m, 27, text("&8Drop dla TOP " + m.top));
                drops(m.top).forEach(m.inv::addItem);
                p.openInventory(m.inv);
            }
            default -> msg(s, "/boss ustaw | dach | filar <1-4> | spawn <now|5s|5min> | godzina <dodaj|usun> <17:00> | drop <1-3> | usun");
        }
        return true;
    }

    private void spawnCommand(CommandSender s, String arg) {
        if (getLoc("spawn") == null) { msg(s, "Najpierw /boss ustaw."); return; }
        if (hitbox != null || cutscene) { msg(s, "Boss już jest."); return; }
        if (arg.equals("now")) { startCutscene(); return; }
        Matcher m = Pattern.compile("(\\d{1,4})(s|min|m|h)").matcher(arg);
        if (!m.matches()) { msg(s, "np. /boss spawn now, 5s, 5min, 1h"); return; }
        long seconds = Long.parseLong(m.group(1)) * (m.group(2).equals("s") ? 1 : m.group(2).equals("h") ? 3600 : 60);
        if (delayed != null) delayed.cancel();
        delayed = Bukkit.getScheduler().runTaskLater(this, this::startCutscene, seconds * 20);
        broadcast("&d&lSakura Boss &7pojawi się za &f" + arg + "&7!");
    }
}
