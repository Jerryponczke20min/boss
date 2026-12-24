package pl.bosy.sakura;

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
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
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
    private final Map<UUID, TextDisplay> huds = new HashMap<>();
    private boolean dying;
    private int castUntil, strikeUntil;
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
        Bukkit.getScheduler().runTaskTimer(this, this::hud, 1, 1);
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

    private static class Debris {
        BlockDisplay e; Location pos; Vector vel;
    }

    private final List<Entity> leds = new ArrayList<>();
    private final List<Debris> debris = new ArrayList<>();
    private final List<Location> faked = new ArrayList<>();
    private final Set<UUID> darkened = new HashSet<>();

    private void led(Location l, Material m) {
        leds.add(l.getWorld().spawn(l, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setBrightness(new Display.Brightness(15, 15));
            b.setTransformation(new Transformation(new Vector3f(-0.15f), new Quaternionf(),
                    new Vector3f(0.3f), new Quaternionf()));
        }));
    }

    private List<Location> line(Location a, Location b, double step) {
        List<Location> list = new ArrayList<>();
        Vector d = b.toVector().subtract(a.toVector());
        int n = Math.max(1, (int) (d.length() / step));
        for (int i = 0; i <= n; i++) list.add(a.clone().add(d.clone().multiply(i / (double) n)));
        return list;
    }

    /** Zapala kolejne LEDy tak, by cala sciezka byla gotowa na koniec etapu. */
    private void light(List<Location> path, int t, int duration) {
        int from = path.size() * t / duration, to = path.size() * (t + 1) / duration;
        for (int i = from; i < to && i < path.size(); i++) led(path.get(i), Material.PURPLE_STAINED_GLASS);
    }

    private boolean startCutscene() {
        Location s = getLoc("spawn");
        if (s == null || cutscene || hitbox != null) return false;
        cutscene = true;
        chunks(true);
        broadcast("&5&lSakura Boss &7budzi się...");

        World w = s.getWorld();
        Location ground = s.clone().add(0, 0.3, 0);
        Location roof = getLoc("dach");
        final Location top = roof != null ? roof : s.clone().add(0, 15, 0);

        List<List<Location>> wraps = new ArrayList<>(), arms = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            Location f = getLoc("filar." + i);
            if (f == null) continue;
            double r = getConfig().getDouble("cutscenka.grubosc-filara", 1.8);
            List<Location> helix = new ArrayList<>();
            double a = 0;
            for (double y = s.getY(); y <= f.getY(); y += 0.12, a += 0.35)
                helix.add(new Location(w, f.getX() + Math.cos(a) * r, y, f.getZ() + Math.sin(a) * r));
            wraps.add(helix);
            arms.add(line(f.clone().subtract(0, 1, 0), top, 0.7));
        }
        List<Location> drop = line(top, ground, 0.6);

        later(new BukkitRunnable() {
            int t = 0;
            Model rising;
            @Override public void run() {
                for (Player p : nearby()) if (darkened.add(p.getUniqueId())) p.setPlayerTime(18000, false);

                if (t < 100) wraps.forEach(path -> light(path, t, 100));          // owijanie filarow
                else if (t < 150) arms.forEach(path -> light(path, t - 100, 50)); // po dachu do srodka
                else if (t < 175) light(drop, t - 150, 25);                       // w dol na ziemie

                if (t < 210 && t % 5 == 0) { // migajace LEDy
                    for (int i = 0; i < leds.size(); i++)
                        ((BlockDisplay) leds.get(i)).setBlock((((i / 3) + t / 5) % 3 == 0
                                ? Material.PEARLESCENT_FROGLIGHT : Material.PURPLE_STAINED_GLASS).createBlockData());
                    w.playSound(ground, Sound.BLOCK_BEACON_POWER_SELECT, 2, 0.5f + t / 140f);
                }
                if (t >= 175 && t < 210) { // ladowanie
                    dust(ground, Color.PURPLE, 2.5f, 60, (210 - t) / 12.0);
                    w.spawnParticle(Particle.END_ROD, ground, 8, 0.5, 0.2, 0.5, 0.2, null, true);
                }
                if (t == 210) {
                    w.spawnParticle(Particle.FLASH, ground.clone().add(0, 2, 0), 60, 3, 3, 3, 0, null, true);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, ground, 8, 2.5, 0.5, 2.5, 0, null, true);
                    w.playSound(ground, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 4, 1);
                    w.playSound(ground, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.6f);
                    for (Player p : nearby()) { // odrzut, zeby nikt nie stal nad dziura
                        Vector away = p.getLocation().toVector().subtract(ground.toVector()).setY(0);
                        if (away.length() > 8) continue;
                        if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                        p.setVelocity(away.normalize().multiply(1.6).setY(0.7));
                    }
                    breakGround(s);
                    rising = new Model(ground.clone().subtract(0, 4.5, 0));
                    model = rising;
                }
                debris.forEach(d -> { d.vel.setY(d.vel.getY() - 0.04); d.pos.add(d.vel); d.e.teleport(d.pos); });
                if (t > 215 && rising != null) {
                    float f = Math.min(1, (t - 215) / 60f);
                    rising.move(ground.clone().subtract(0, 4.5 * (1 - f), 0));
                    if (t % 2 == 0) rising.animate(t, false, true, false);
                    w.spawnParticle(Particle.CHERRY_LEAVES, ground.clone().add(0, 2, 0), 20, 2, 2, 2, 0, null, true);
                }
                if (++t > 300) { // wszystko wraca do normy
                    cancel();
                    restoreArena();
                    spawnBoss(ground);
                }
            }
        }, 0, 1);
        return true;
    }

    /** Dziura tylko po stronie klienta - mapa nie jest niszczona. */
    private void breakGround(Location s) {
        World w = s.getWorld();
        int floor = s.getBlockY() - 1;
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++) {
                if (x * x + z * z > 17) continue;
                for (int y = floor - 1; y <= floor; y++) {
                    Block b = w.getBlockAt(s.getBlockX() + x, y, s.getBlockZ() + z);
                    if (b.getType().isAir()) continue;
                    faked.add(b.getLocation());
                    nearby().forEach(p -> p.sendBlockChange(b.getLocation(), Material.AIR.createBlockData()));
                    if (y != floor || random.nextInt(3) == 0) continue;
                    Debris d = new Debris();
                    d.pos = b.getLocation().add(0, 1, 0);
                    d.vel = new Vector(x * 0.07 + random.nextDouble(-0.08, 0.08), random.nextDouble(0.35, 0.8),
                            z * 0.07 + random.nextDouble(-0.08, 0.08));
                    d.e = w.spawn(d.pos, BlockDisplay.class, e -> {
                        e.setBlock(b.getBlockData());
                        e.setPersistent(false);
                        e.setTeleportDuration(2);
                    });
                    debris.add(d);
                }
            }
    }

    private void restoreArena() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (Location l : faked)
                if (p.getWorld().equals(l.getWorld())) p.sendBlockChange(l, l.getBlock().getBlockData());
            if (darkened.contains(p.getUniqueId())) p.resetPlayerTime();
        }
        faked.clear();
        darkened.clear();
        leds.forEach(Entity::remove);
        leds.clear();
        debris.forEach(d -> d.e.remove());
        debris.clear();
    }

    private void dust(Location l, Color c, float size, int count, double spread) {
        l.getWorld().spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0,
                new Particle.DustOptions(c, size), true);
    }

    // ---------- boss ----------
    private void spawnBoss(Location at) {
        cutscene = false;
        hp = getConfig().getDouble("hp", 10000);
        dying = false;
        damage.clear();
        ticks = 0;
        castUntil = 0;
        strikeUntil = 0;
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
        double max = getConfig().getDouble("hp", 10000);
        bar.setTitle("§d§l✿ Sakura Boss ✿ §f" + (int) Math.ceil(hp) + "/" + (int) max);
        bar.setProgress(Math.max(0, Math.min(1, hp / max)));
    }

    private void cleanup() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        restoreArena();
        huds.values().forEach(Entity::remove);
        huds.clear();
        dying = false;
        if (hitbox != null) hitbox.remove();
        if (model != null) model.remove();
        if (bar != null) bar.removeAll();
        hitbox = null; model = null; bar = null; cutscene = false;
        chunks(false);
    }

    private void tick() {
        if (hitbox == null || dying) return;
        if (!hitbox.isValid()) { cleanup(); return; }
        ticks += 2;
        Location spawn = getLoc("spawn");
        if (spawn == null) { cleanup(); return; }
        List<Player> near = nearby();
        for (Player p : new ArrayList<>(bar.getPlayers())) if (!near.contains(p)) bar.removePlayer(p);
        near.forEach(bar::addPlayer);

        boolean walking = false;
        Player target = targets().stream()
                .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(core))).orElse(null);
        if (target != null) {
            Vector d = target.getLocation().toVector().subtract(core.toVector()).setY(0);
            double dist = d.length();
            if (dist > 0.1) core.setYaw((float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())));
            if (dist > 3.5) {
                Location next = core.clone().add(d.normalize().multiply(0.18));
                if (next.distanceSquared(spawn) < radius() * radius() * 0.5) { core = next; walking = true; }
            } else if (ticks % 30 == 0) { hurt(target, 8); strikeUntil = ticks + 8; }
        }
        Location visual = core.clone().add(0, Math.sin(ticks / 15.0) * 0.25, 0);
        model.move(visual);
        model.animate(ticks, walking, ticks < castUntil, ticks < strikeUntil);
        hitbox.teleport(visual);

        // pierscien i platki wokol bossa
        for (int i = 0; i < 6; i++) {
            double ang = ticks / 10.0 + i * 0.18;
            dust(visual.clone().add(Math.cos(ang) * 2.8, 1.8 + Math.sin(ang) * 0.4, Math.sin(ang) * 2.8),
                    Color.fromRGB(255, 130, 230), 1.4f, 1, 0);
        }
        visual.getWorld().spawnParticle(Particle.CHERRY_LEAVES, visual.clone().add(0, 3, 0), 3, 2.5, 1.5, 2.5);

        boolean rage = hp < getConfig().getDouble("hp", 10000) / 2;
        if (!targets().isEmpty() && ticks % (rage ? 100 : 160) == 0) skill(random.nextInt(5));
    }

    private void hurt(Player p, double dmg) {
        p.damage(dmg * getConfig().getDouble("mnoznik-obrazen", 1.0));
    }

    // ---------- umiejetnosci ----------
    private void skill(int nr) {
        castUntil = ticks + 40;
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
        if (dying) { e.setCancelled(true); return; }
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
        if (hp <= 0) {
            dying = true;
            Bukkit.getScheduler().runTask(this, this::deathAnimation);
        }
    }

    private List<Map.Entry<UUID, Double>> ranking() {
        return damage.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed()).toList();
    }

    private String name(UUID id) { return Objects.toString(Bukkit.getOfflinePlayer(id).getName(), "?"); }

    private void deathAnimation() {
        if (hitbox == null) return;
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t += 2;
                if (t >= 60) { cancel(); die(); return; }
                model.die(t / 60f);
                model.move(core.clone().add(0, t / 20.0, 0));
                core.getWorld().spawnParticle(Particle.CHERRY_LEAVES, core.clone().add(0, 2, 0), 40, 1.5, 1.5, 1.5);
                if (t % 10 == 0) core.getWorld().playSound(core, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 3, 0.6f);
            }
        }, 0, 2);
    }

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

    // ---------- topka po lewej stronie ekranu ----------
    private void hud() {
        List<Player> near = hitbox == null ? List.of() : nearby();
        huds.entrySet().removeIf(en -> {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null && near.contains(p)) return false;
            en.getValue().remove();
            return true;
        });
        if (near.isEmpty()) return;
        List<Map.Entry<UUID, Double>> top = ranking();
        float x = (float) getConfig().getDouble("hud.x", -1.6), y = (float) getConfig().getDouble("hud.y", 0),
                z = (float) getConfig().getDouble("hud.odleglosc", 2), size = (float) getConfig().getDouble("hud.rozmiar", 0.4);
        for (Player p : near) {
            Location eye = p.getEyeLocation();
            eye.setYaw(0);
            eye.setPitch(0);
            TextDisplay d = huds.get(p.getUniqueId());
            if (d == null || !d.isValid()) {
                d = p.getWorld().spawn(eye, TextDisplay.class, t -> {
                    t.setPersistent(false);
                    t.setVisibleByDefault(false);
                    t.setBillboard(Display.Billboard.CENTER);
                    t.setAlignment(TextDisplay.TextAlignment.LEFT);
                    t.setSeeThrough(true);
                    t.setTeleportDuration(1);
                    t.setBrightness(new Display.Brightness(15, 15));
                    t.setTransformation(new Transformation(new Vector3f(x, y, -z), new Quaternionf(),
                            new Vector3f(size), new Quaternionf()));
                });
                p.showEntity(this, d);
                huds.put(p.getUniqueId(), d);
            }
            StringBuilder sb = new StringBuilder("&d&l✿ TOPKA BOSSA ✿");
            for (int i = 0; i < Math.min(5, top.size()); i++)
                sb.append("\n&d").append(i + 1).append(". &f").append(name(top.get(i).getKey()))
                        .append(" &7").append(top.get(i).getValue().intValue());
            sb.append("\n\n&7Twoje dmg: &d").append(damage.getOrDefault(p.getUniqueId(), 0.0).intValue());
            d.text(text(sb.toString()));
            d.teleport(eye);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        TextDisplay d = huds.remove(e.getPlayer().getUniqueId());
        if (d != null) d.remove();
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
