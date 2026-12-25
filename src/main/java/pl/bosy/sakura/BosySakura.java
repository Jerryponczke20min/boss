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
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import net.kyori.adventure.title.Title;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.scoreboard.*;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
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
    private final Set<UUID> sidebar = new HashSet<>();
    private boolean dying;
    private long deadline;
    private final List<Chain> chains = new ArrayList<>();
    private Hand hand;
    private Spear spear;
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
        Bukkit.getScheduler().runTaskTimer(this, this::boards, 10, 10);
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
            if (hasArena()) {
                if (inArena(p.getLocation(), 6)) list.add(p);
                continue;
            }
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
            b.setGlowing(true);
            b.setGlowColorOverride(Color.fromRGB(190, 40, 255));
            b.setViewRange(3);
            b.setTransformation(new Transformation(new Vector3f(-0.2f), new Quaternionf(),
                    new Vector3f(0.4f), new Quaternionf()));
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
        for (int i = from; i < to && i < path.size(); i++) {
            led(path.get(i), Material.PEARLESCENT_FROGLIGHT);
            dust(path.get(i), Color.fromRGB(180, 0, 255), 2.5f, 3, 0.25);
        }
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
            Location emerge;
            @Override public void run() {
                for (Player p : nearby()) if (darkened.add(p.getUniqueId())) p.setPlayerTime(18000, false);

                if (t < 100) wraps.forEach(path -> light(path, t, 100));          // owijanie filarow
                else if (t < 150) arms.forEach(path -> light(path, t - 100, 50)); // po dachu do srodka
                else if (t < 175) light(drop, t - 150, 25);                       // w dol na ziemie

                if (t < 210 && t % 5 == 0) { // migajace LEDy
                    for (int i = 0; i < leds.size(); i++)
                        ((BlockDisplay) leds.get(i)).setBlock((((i / 3) + t / 5) % 3 == 0
                                ? Material.SEA_LANTERN : Material.PEARLESCENT_FROGLIGHT).createBlockData());
                    for (int i = t / 5 % 4; i < leds.size(); i += 4)
                        dust(leds.get(i).getLocation(), Color.fromRGB(200, 60, 255), 2f, 1, 0.15);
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
                    w.playSound(ground, Sound.ENTITY_WARDEN_ROAR, 4, 0.8f);
                    w.strikeLightningEffect(ground);
                    for (int i = 0; i < 6; i++) {
                        double ang = Math.PI * i / 3;
                        w.strikeLightningEffect(ground.clone().add(Math.cos(ang) * 8, 0, Math.sin(ang) * 8));
                    }
                    breakGround(s);
                    emerge = ground.clone();
                    Player first = targets().stream().findFirst().orElse(null);
                    if (first != null) {
                        Vector d = first.getLocation().toVector().subtract(ground.toVector());
                        emerge.setYaw((float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())));
                    }
                    rising = new Model(emerge.clone().subtract(0, 10, 0));
                    model = rising;
                }
                if (t >= 210 && t < 240) { // fala uderzeniowa i slup swiatla
                    double r = (t - 209) * 0.7;
                    for (double ang = 0; ang < Math.PI * 2; ang += 0.5 / r) {
                        Location l = ground.clone().add(Math.cos(ang) * r, 0.3, Math.sin(ang) * r);
                        dust(l, Color.fromRGB(190, 40, 255), 3f, 1, 0.1);
                        if (t % 4 == 0) w.spawnParticle(Particle.EXPLOSION, l, 1);
                    }
                    for (double y = 0; y < 25; y += 0.6)
                        dust(ground.clone().add(0, y, 0), Color.fromRGB(255, 120, 255), 3f, 3, 0.7);
                }
                if (t == 220 || t == 232) {
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, ground.clone().add(0, 2, 0), 5, 3, 1, 3, 0, null, true);
                    w.playSound(ground, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.5f);
                }
                moveDebris();
                if (t > 215 && rising != null) breakFree(t, rising, emerge);
                if (++t > 450) { // wszystko wraca do normy
                    cancel();
                    restoreArena();
                    spawnBoss(emerge);
                }
            }
        }, 0, 1);
        return true;
    }

    private void moveDebris() {
        for (Debris d : debris) {
            d.vel.setY(d.vel.getY() - 0.035);
            d.pos.add(d.vel);
            d.pos.setYaw(d.pos.getYaw() + 17); // obracaja sie w locie
            d.e.teleport(d.pos);
        }
    }

    // lancuchy trzymajace bossa w ziemi: punkty zaczepienia wzgledem bossa (x, z)
    private static final double[][] ANCHORS = {{-8, 4}, {8, 4}, {-9, -1}, {9, -1}, {-7, -6}, {7, -6}};

    private static Location relative(Location base, double x, double y, double z) {
        Vector v = new Vector(x, 0, z).rotateAroundY(Math.toRadians(-base.getYaw()));
        return base.clone().add(v.getX(), y, v.getZ());
    }

    private void breakFree(int t, Model m, Location emerge) {
        World w = emerge.getWorld();
        double off;
        float struggle = -1;
        if (t < 260) off = -10 + (t - 215) / 45.0 * 5;
        else if (t < 370) {
            off = -5 + (t - 260) / 110.0 * 1.2 + Math.sin(t * 0.9) * 0.3;
            struggle = (t - 260) / 110f;
        } else off = Math.min(0, -3.8 + (t - 370) / 35.0 * 3.8);
        Location pos = emerge.clone().add(0, off, 0);
        if (t % 2 == 0) {
            m.move(pos);
            m.animate(t, 0, false, t >= 370, false, struggle);
        }
        if (t == 232)
            for (double[] a : ANCHORS) chains.add(new Chain(relative(emerge, a[0], 0, a[1]), m.wrist(pos, a[0] < 0 ? 0 : 1)));
        if (t % 2 == 0)
            for (int i = 0; i < chains.size() && i < ANCHORS.length; i++) {
                if (chains.get(i).links.isEmpty()) continue;
                Location hand = m.wrist(pos, ANCHORS[i][0] < 0 ? 0 : 1);
                chains.get(i).set(relative(emerge, ANCHORS[i][0], 0, ANCHORS[i][1]), hand);
                if (t % 6 == 0) drip(hand);
            }
        if (struggle >= 0 && t % 12 == 0) {
            w.playSound(emerge, Sound.BLOCK_CHAIN_PLACE, 4, 0.5f);
            w.playSound(emerge, Sound.BLOCK_CHERRY_WOOD_BREAK, 3, 0.5f);
        }
        if (t == 305) { snap(4); snap(5); }
        if (t == 340) { snap(2); snap(3); roar(); }
        if (t == 370) { snap(0); snap(1); roar(); }
        if (t == 405) {
            roar();
            w.spawnParticle(Particle.FLASH, emerge.clone().add(0, 5, 0), 30, 2, 2, 2, 0, null, true);
            w.spawnParticle(Particle.CHERRY_LEAVES, emerge.clone().add(0, 4, 0), 600, 5, 4, 5, 0, null, true);
        }
    }

    /** Zrywa lancuch - ogniwa rozlatuja sie na boki. */
    private void snap(int i) {
        if (i >= chains.size()) return;
        Chain c = chains.get(i);
        if (c.links.isEmpty()) return;
        Location mid = c.links.get(c.links.size() / 2).getLocation();
        mid.getWorld().playSound(mid, Sound.BLOCK_ANVIL_LAND, 2, 1.6f);
        mid.getWorld().playSound(mid, Sound.ITEM_SHIELD_BREAK, 3, 0.6f);
        mid.getWorld().spawnParticle(Particle.EXPLOSION, mid, 3, 0.5, 0.5, 0.5, 0, null, true);
        for (BlockDisplay link : c.links) {
            Debris d = new Debris();
            d.e = link;
            d.pos = link.getLocation();
            d.vel = new Vector(random.nextDouble(-0.3, 0.3), random.nextDouble(0.1, 0.5), random.nextDouble(-0.3, 0.3));
            debris.add(d);
        }
        c.links.clear();
    }

    /** Rozowa krew kapiaca z lancuchow. */
    private void drip(Location l) {
        l.getWorld().spawnParticle(Particle.FALLING_DUST, l, 4, 0.15, 0.1, 0.15, 0,
                Material.PINK_CONCRETE_POWDER.createBlockData(), true);
        dust(l, Color.fromRGB(255, 70, 160), 1.6f, 2, 0.12);
    }

    /** Dziura tylko po stronie klienta - mapa nie jest niszczona. */
    private void breakGround(Location s) {
        World w = s.getWorld();
        int floor = s.getBlockY() - 1;
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                if (x * x + z * z > 36) continue;
                for (int y = floor - 1; y <= floor; y++) {
                    Block b = w.getBlockAt(s.getBlockX() + x, y, s.getBlockZ() + z);
                    if (b.getType().isAir()) continue;
                    faked.add(b.getLocation());
                    nearby().forEach(p -> p.sendBlockChange(b.getLocation(), Material.AIR.createBlockData()));
                    if (y != floor) continue;
                    for (int copy = 0; copy < 2; copy++) {
                    Debris d = new Debris();
                    d.pos = b.getLocation().add(0, 1, 0);
                    d.vel = new Vector(x * 0.08 + random.nextDouble(-0.15, 0.15), random.nextDouble(0.4, 1.1),
                            z * 0.08 + random.nextDouble(-0.15, 0.15));
                    float size = (float) random.nextDouble(0.3, 1.1);
                    d.e = w.spawn(d.pos, BlockDisplay.class, e -> {
                        e.setBlock(b.getBlockData());
                        e.setPersistent(false);
                        e.setTeleportDuration(2);
                        e.setTransformation(new Transformation(new Vector3f(-size / 2),
                                new Quaternionf().rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6),
                                new Vector3f(size), new Quaternionf()));
                    });
                    debris.add(d);
                    }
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
        hp = getConfig().getDouble("zycie", 5000);
        dying = false;
        damage.clear();
        ticks = 0;
        castUntil = 0;
        strikeUntil = 0;
        core = at.clone();
        deadline = System.currentTimeMillis() + getConfig().getLong("czas-na-bossa-min", 15) * 60_000L;
        chains.forEach(Chain::remove);
        chains.clear();
        hitbox = at.getWorld().spawn(at, Husk.class, h -> {
            h.setAdult();
            h.setAI(false);
            h.setSilent(true);
            h.setInvisible(true);
            h.setPersistent(false);
            h.setRemoveWhenFarAway(false);
            h.getEquipment().clear();
            h.setCanPickupItems(false);
            h.getAttribute(Attribute.SCALE).setBaseValue(4.0);
        });
        bar = Bukkit.createBossBar("", BarColor.PINK, BarStyle.SOLID);
        updateBar();
        broadcast("&d&l✿ Sakura Boss &fpojawił się! ✿");
    }

    // ryk grany kazdemu przy jego uszach, na glownym suwaku glosnosci
    private void roar() {
        for (Player p : nearby()) {
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_ROAR, SoundCategory.MASTER, 1f, 0.7f);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.MASTER, 0.8f, 0.6f);
        }
    }

    private void updateBar() {
        if (bar == null) return;
        double max = getConfig().getDouble("zycie", 5000);
        long left = Math.max(0, (deadline - System.currentTimeMillis()) / 1000);
        bar.setTitle("§d§l✿ Sakura Boss ✿ §f" + (int) Math.ceil(hp) + "/" + (int) max
                + " §7(" + left / 60 + ":" + String.format("%02d", left % 60) + ")");
        bar.setProgress(Math.max(0, Math.min(1, hp / max)));
    }

    private void cleanup() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        restoreArena();
        chains.forEach(Chain::remove);
        chains.clear();
        if (hand != null) hand.remove();
        hand = null;
        if (spear != null) spear.remove();
        spear = null;
        new ArrayList<>(sidebar).forEach(this::hideBoard);
        fx.forEach(Entity::remove);
        fx.clear();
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
        if (System.currentTimeMillis() > deadline) {
            broadcast("&dSakura Boss &7zniknął - nikt go nie pokonał na czas.");
            core.getWorld().spawnParticle(Particle.CHERRY_LEAVES, core.clone().add(0, 5, 0), 600, 4, 4, 4, 0, null, true);
            cleanup();
            return;
        }
        ticks += 2;
        if (ticks % 20 == 0) updateBar();
        if (ticks % 240 == 0) roar(); // co 12 sekund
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
            if (dist > 5) {
                Location next = core.clone().add(d.normalize().multiply(0.18));
                boolean allowed = hasArena() ? inArena(next, -1.5) : next.distanceSquared(spawn) < radius() * radius() * 0.5;
                if (allowed) { core = next; walking = true; }
            } else if (ticks % 30 == 0) { hurt(target, 8); strikeUntil = ticks + 8; }
        }
        Location visual = core.clone().add(0, Math.sin(ticks / 15.0) * 0.25, 0);
        model.move(visual);
        model.animate(ticks, 0, walking, ticks < castUntil, ticks < strikeUntil, -1);
        if (ticks % 8 == 0)
            for (int side = 0; side < 2; side++) drip(model.wrist(visual, side).subtract(0, 1.5, 0));
        hitbox.teleport(visual);

        // pierscien i platki wokol bossa
        for (int i = 0; i < 6; i++) {
            double ang = ticks / 10.0 + i * 0.18;
            dust(visual.clone().add(Math.cos(ang) * 5, 3 + Math.sin(ang) * 0.6, Math.sin(ang) * 5),
                    Color.fromRGB(255, 130, 230), 1.4f, 1, 0);
        }
        visual.getWorld().spawnParticle(Particle.CHERRY_LEAVES, visual.clone().add(0, 3, 0), 3, 2.5, 1.5, 2.5);

        boolean rage = hp < getConfig().getDouble("zycie", 5000) / 2;
        if (!targets().isEmpty() && ticks % (rage ? 100 : 160) == 0) skill(random.nextInt(5));
    }

    private void hurt(Player p, double dmg) {
        p.damage(dmg * getConfig().getDouble("mnoznik-obrazen", 1.0));
    }

    // ---------- umiejetnosci ----------
    private final List<Entity> fx = new ArrayList<>();

    private void after(long delay, Runnable r) { tasks.add(Bukkit.getScheduler().runTaskLater(this, r, delay)); }

    /** Kupka blokow trzymajaca sie razem. */
    private List<BlockDisplay> clump(Location at, Material m, int n, double spread, float size) {
        List<BlockDisplay> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Vector3f off = new Vector3f((float) random.nextDouble(-spread, spread),
                    (float) random.nextDouble(-spread, spread), (float) random.nextDouble(-spread, spread));
            Quaternionf rot = new Quaternionf().rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, 0);
            Vector3f corner = new Vector3f(off).sub(new Vector3f(size / 2).rotate(rot));
            list.add(at.getWorld().spawn(at, BlockDisplay.class, b -> {
                b.setBlock(m.createBlockData());
                b.setPersistent(false);
                b.setTeleportDuration(2);
                b.setBrightness(new Display.Brightness(15, 15));
                b.setTransformation(new Transformation(corner, rot, new Vector3f(size), new Quaternionf()));
            }));
        }
        fx.addAll(list);
        return list;
    }

    private void vanish(List<BlockDisplay> list) {
        fx.removeAll(list);
        list.forEach(Entity::remove);
    }

    /** Rzuca kupke; homing = cel do gonienia albo null. */
    private void fling(Location from, Vector velocity, Player homing, List<BlockDisplay> list,
                       double dmg, int life, Set<UUID> hit) {
        later(new BukkitRunnable() {
            final Location pos = from.clone();
            Vector vel = velocity.clone();
            int t = 0;
            @Override public void run() {
                if (homing != null && homing.isOnline() && homing.getWorld().equals(pos.getWorld())) {
                    Vector to = homing.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                    if (to.lengthSquared() > 0.01)
                        vel = vel.multiply(0.85).add(to.normalize().multiply(velocity.length() * 0.15));
                }
                pos.add(vel);
                pos.setYaw(t * 28);
                list.forEach(b -> b.teleport(pos));
                pos.getWorld().spawnParticle(Particle.CHERRY_LEAVES, pos, 8, 0.5, 0.5, 0.5);
                for (Player p : targets()) {
                    if (p.getLocation().add(0, 1, 0).distanceSquared(pos) > 2.6 || !hit.add(p.getUniqueId())) continue;
                    hurt(p, dmg);
                    p.setVelocity(vel.clone().setY(0).multiply(0.8).setY(0.45));
                    pos.getWorld().spawnParticle(Particle.EXPLOSION, pos, 2);
                    pos.getWorld().playSound(pos, Sound.BLOCK_CHERRY_LEAVES_BREAK, 2, 0.6f);
                    cancel();
                    vanish(list);
                    return;
                }
                if (++t > life) { cancel(); vanish(list); }
            }
        }, 0, 1);
    }

    private void skill(int nr) {
        castUntil = ticks + 45;
        Location c = core.clone();
        World w = c.getWorld();
        String[] names = {"Tsunami Liści", "Wir Płatków", "Korzenie Sakury", "Deszcz Kwiatów", "Kula Sakury"};
        nearby().forEach(p -> p.sendActionBar(text("&d&lSakura Boss: &f" + names[nr])));
        w.playSound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 2, 1.2f);
        switch (nr) {
            case 0 -> { // trzy sciany z kupek lisci lecace w gracza
                for (int wave = 0; wave < 3; wave++)
                    after(15 + wave * 14, () -> {
                        for (Player p : targets()) {
                            Vector dir = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                            if (dir.lengthSquared() < 0.01) continue;
                            dir.normalize();
                            Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                            Set<UUID> hit = new HashSet<>();
                            for (int i = -3; i <= 3; i++) {
                                Location from = c.clone().add(side.clone().multiply(i * 1.2))
                                        .add(0, 0.8 + (3 - Math.abs(i)) * 0.25, 0);
                                fling(from, dir.clone().multiply(0.65), null,
                                        clump(from, Material.CHERRY_LEAVES, 9, 0.6, 0.55f), 9, 40, hit);
                            }
                        }
                        w.playSound(c, Sound.ENTITY_BREEZE_SHOOT, 3, 0.5f);
                    });
            }
            case 1 -> { // wir, ktory przyciaga, a potem rozrzuca kupki
                List<List<BlockDisplay>> ring = new ArrayList<>();
                for (int i = 0; i < 12; i++) ring.add(clump(c, Material.CHERRY_LEAVES, 6, 0.45, 0.5f));
                later(new BukkitRunnable() {
                    int t = 0;
                    @Override public void run() {
                        t += 2;
                        for (int i = 0; i < ring.size(); i++) {
                            double a = t / 6.0 + i * Math.PI / 6, r = 9 - t / 10.0;
                            Location l = c.clone().add(Math.cos(a) * r, 0.5 + (i % 4) * 0.8, Math.sin(a) * r);
                            l.setYaw(t * 12);
                            ring.get(i).forEach(b -> b.teleport(l));
                            dust(l, Color.fromRGB(255, 60, 220), 2f, 2, 0.3);
                        }
                        for (Player p : targets()) {
                            double dist = p.getLocation().distance(c);
                            if (dist < 14 && dist > 2)
                                p.setVelocity(p.getVelocity().add(c.toVector().subtract(p.getLocation().toVector())
                                        .normalize().multiply(0.12)));
                        }
                        if (t < 60) return;
                        cancel();
                        w.spawnParticle(Particle.EXPLOSION_EMITTER, c.clone().add(0, 1, 0), 3);
                        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 3, 0.8f);
                        Set<UUID> hit = new HashSet<>();
                        for (int i = 0; i < ring.size(); i++) {
                            double a = i * Math.PI / 6;
                            fling(c.clone().add(0, 1, 0), new Vector(Math.cos(a) * 0.8, 0, Math.sin(a) * 0.8),
                                    null, ring.get(i), 14, 18, hit);
                        }
                    }
                }, 0, 2);
            }
            case 2 -> targets().forEach(p -> zone(p.getLocation(), 2, 25, l -> {
                List<BlockDisplay> roots = new ArrayList<>();
                for (int i = 0; i < 7; i++) {
                    Location at = l.clone().add(random.nextDouble(-1.3, 1.3), 0, random.nextDouble(-1.3, 1.3));
                    at.setYaw(0);
                    at.setPitch(0);
                    float h = (float) random.nextDouble(2, 3.8);
                    BlockDisplay b = w.spawn(at, BlockDisplay.class, e -> {
                        e.setBlock(Material.CRIMSON_STEM.createBlockData());
                        e.setPersistent(false);
                        e.setTransformation(new Transformation(new Vector3f(-0.2f, 0, -0.2f), new Quaternionf(),
                                new Vector3f(0.4f, 0.01f, 0.4f), new Quaternionf()));
                    });
                    after(2, () -> {
                        b.setInterpolationDelay(0);
                        b.setInterpolationDuration(4);
                        b.setTransformation(new Transformation(new Vector3f(-0.2f, 0, -0.2f), new Quaternionf(),
                                new Vector3f(0.4f, h, 0.4f), new Quaternionf()));
                    });
                    roots.add(b);
                }
                fx.addAll(roots);
                w.playSound(l, Sound.BLOCK_ROOTS_BREAK, 3, 0.5f);
                after(30, () -> vanish(roots));
            }, 8, new Vector(0, 1.1, 0)));
            case 3 -> { // kupki spadajace z nieba
                for (int i = 0; i < 14; i++) {
                    Location l = c.clone().add(random.nextDouble(-12, 12), 0, random.nextDouble(-12, 12));
                    if (i < targets().size()) l = targets().get(i).getLocation();
                    final Location spot = l;
                    int delay = 30 + i * 3;
                    zone(spot, 2.5, delay, x -> {
                        w.spawnParticle(Particle.EXPLOSION, x, 3, 1, 0.2, 1);
                        w.spawnParticle(Particle.CHERRY_LEAVES, x.clone().add(0, 1, 0), 60, 1.5, 0.5, 1.5);
                        w.playSound(x, Sound.ENTITY_GENERIC_EXPLODE, 1, 1.4f);
                    }, 9, null);
                    after(delay - 16, () -> {
                        Location from = spot.clone().add(0, 14, 0);
                        fling(from, new Vector(0, -0.9, 0), null,
                                clump(from, Material.CHERRY_LEAVES, 12, 0.7, 0.6f), 9, 15, new HashSet<>());
                    });
                }
            }
            default -> targets().forEach(p -> after(20, () -> { // wielka kula goniaca gracza
                Location from = c.clone().add(0, 4, 0);
                List<BlockDisplay> orb = clump(from, Material.PEARLESCENT_FROGLIGHT, 8, 0.3, 0.6f);
                orb.addAll(clump(from, Material.CHERRY_LEAVES, 14, 0.9, 0.45f));
                Vector dir = p.getLocation().toVector().subtract(from.toVector());
                if (dir.lengthSquared() > 0.01)
                    fling(from, dir.normalize().multiply(0.5), p, orb, 13, 70, new HashSet<>());
                else vanish(orb);
            }));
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
        hitbox.getWorld().spawnParticle(Particle.BLOCK, hitbox.getLocation().add(0, 3.5, 0), 20, 0.8, 1.2, 0.8,
                Material.PINK_CONCRETE.createBlockData()); // rozowa krew
        e.setDamage(0); // wlasne HP, bo Minecraft ogranicza zdrowie mobow
        hp -= dealt;
        damage.merge(p.getUniqueId(), dealt, Double::sum);
        updateBar();
        double half = getConfig().getDouble("zycie", 5000) / 2;
        if (hp > 0 && hp < half && hp + dealt >= half) roar(); // wsciekly ponizej polowy
        if (hp <= 0) {
            dying = true;
            Bukkit.getScheduler().runTask(this, this::defeat);
        }
    }

    private List<Map.Entry<UUID, Double>> ranking() {
        return damage.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed()).toList();
    }

    private String name(UUID id) { return Objects.toString(Bukkit.getOfflinePlayer(id).getName(), "?"); }

    private void defeat() {
        if (hitbox == null) return;
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        fx.forEach(Entity::remove);
        fx.clear();
        roar();
        rewards();
        bar.removeAll();
        hitbox.remove();

        List<Location> anchors = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            Location f = getLoc("filar." + i);
            if (f != null) anchors.add(f.clone().subtract(0, 1, 0));
        }
        if (anchors.size() < 2)
            for (int x = -1; x <= 1; x += 2)
                for (int z = -1; z <= 1; z += 2) anchors.add(core.clone().add(x * 10, 20, z * 10));
        int[] side = new int[anchors.size()];
        for (int i = 0; i < side.length; i++) {
            Vector v = anchors.get(i).toVector().subtract(core.toVector())
                    .rotateAroundY(Math.toRadians(core.getYaw()));
            side[i] = v.getX() < 0 ? 0 : 1;
        }
        // caly final trwa tyle sekund, z czego reka zajmuje ostatnie 25 s
        int hang = Math.max(300, getConfig().getInt("final-sekundy", 60) * 20 - 500);

        // gdzie wbije sie wlocznia: przed bossem
        Vector front = new Vector(0, 0, 1).rotateAroundY(Math.toRadians(-core.getYaw()));
        Location far = core.clone().add(front.clone().multiply(14));
        final Location target = hasArena() && !inArena(far, -1) ? core.clone().add(front.clone().multiply(7)) : far;
        final Vector3f stuck = new Vector3f((float) front.getX() * .35f, -1, (float) front.getZ() * .35f).normalize();
        model.jerk = 0;
        model.move(core);

        later(new BukkitRunnable() {
            int t = 0;
            Location from, landing;
            @Override public void run() {
                t += 2;
                World w = core.getWorld();
                // 1. zamach i rzut wlocznia
                if (t <= 30) model.animate(t, 0, false, t < 20, t >= 20, -1);
                if (t == 30) {
                    from = model.grip(core);
                    landing = target.clone().add(-stuck.x * 7, -stuck.y * 7, -stuck.z * 7);
                    model.dropSpear();
                    spear = new Spear(from);
                    w.playSound(core, Sound.ITEM_TRIDENT_THROW, 4, 0.6f);
                }
                if (t >= 30 && t <= 60) {
                    double f = (t - 30) / 30.0;
                    Vector d = landing.toVector().subtract(from.toVector()).multiply(f);
                    Location at = from.clone().add(d).add(0, Math.sin(Math.PI * f) * 6, 0);
                    Vector3f aim = new Vector3f((float) front.getX(), (float) (0.8 - 1.8 * f), (float) front.getZ());
                    spear.update(at, f >= 1 ? stuck : aim);
                    w.spawnParticle(Particle.CHERRY_LEAVES, at, 20, 0.5, 0.5, 0.5);
                }
                if (t == 60) {
                    w.playSound(target, Sound.ITEM_TRIDENT_HIT_GROUND, 4, 0.5f);
                    w.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 3, 0.8f);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, target, 3, 1, 0.3, 1, 0, null, true);
                    igniteAround(target);
                }
                if (t > 60 && t % 4 == 0) burn(target);

                // 2. pada na kolana
                float kneel = Math.max(0, Math.min(1, (t - 50) / 50f));
                int phase = t % 160; // co 8 sekund jedno mocne, plynne szarpniecie
                boolean yank = t > 180 && phase < 40;
                if (t > 30) {
                    model.jerk = yank ? (float) Math.pow(Math.sin(Math.PI * phase / 40.0), 2) : 0;
                    model.animate(t, kneel, false, false, false, -1);
                }
                if (yank && phase == 8) groan();

                // 3. lancuchy spadaja i go trzymaja
                if (t == 100) {
                    anchors.forEach(a -> chains.add(new Chain(a, a.clone().subtract(0, 2, 0))));
                    w.playSound(core, Sound.ENTITY_WARDEN_DEATH, 4, 0.8f);
                }
                if (t > 100 && (t <= 160 || yank || t % 10 == 0)) {
                    double f = Math.min(1, (t - 100) / 50.0);
                    for (int i = 0; i < chains.size(); i++) {
                        Location top = anchors.get(i);
                        Vector d = model.wrist(core, side[i]).toVector().subtract(top.toVector()).multiply(f);
                        chains.get(i).set(top, top.clone().add(d));
                    }
                }
                if (t == 150) {
                    w.playSound(core, Sound.BLOCK_ANVIL_LAND, 4, 0.7f);
                    w.playSound(core, Sound.BLOCK_CHAIN_PLACE, 4, 0.5f);
                }
                if (t > 150 && t % 6 == 0) {
                    drip(model.wrist(core, 0));
                    drip(model.wrist(core, 1));
                    for (Chain c : chains)
                        if (!c.links.isEmpty()) drip(c.links.get(random.nextInt(c.links.size())).getLocation());
                }
                if (t >= hang) {
                    cancel();
                    takeByHand(target);
                }
            }
        }, 0, 2);
    }

    /** Ogien tylko po stronie klienta - niczego nie niszczy. */
    private void igniteAround(Location center) {
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++) {
                if (x * x + z * z > 10 || random.nextInt(4) == 0) continue;
                Block b = center.getBlock().getRelative(x, 0, z);
                if (!b.getType().isAir() || !b.getRelative(0, -1, 0).getType().isSolid()) continue;
                faked.add(b.getLocation());
                nearby().forEach(p -> p.sendBlockChange(b.getLocation(), Material.FIRE.createBlockData()));
            }
    }

    private void burn(Location center) {
        World w = center.getWorld();
        w.spawnParticle(Particle.FLAME, center.clone().add(0, 0.4, 0), 25, 1.8, 0.3, 1.8, 0.02, null, true);
        w.spawnParticle(Particle.LAVA, center, 2, 1.5, 0.1, 1.5);
        dust(center.clone().add(0, 1, 0), Color.fromRGB(255, 60, 170), 2.5f, 8, 1.2);
        if (random.nextInt(8) == 0) w.playSound(center, Sound.BLOCK_FIRE_AMBIENT, 3, 1);
    }

    private void groan() {
        core.getWorld().playSound(core, Sound.ENTITY_WARDEN_HURT, 3, 0.5f);
        core.getWorld().playSound(core, Sound.ENTITY_RAVAGER_STUNNED, 2, 0.7f);
        core.getWorld().playSound(core, Sound.BLOCK_CHAIN_PLACE, 3, 0.5f);
    }

    private void scream() {
        for (Player p : nearby()) {
            p.showTitle(Title.title(text(""), text("&d&lNIEEEEEEEE!!!")));
            p.playSound(p.getLocation(), Sound.ENTITY_GHAST_SCREAM, SoundCategory.MASTER, 1f, 0.55f);
            p.playSound(p.getLocation(), Sound.ENTITY_GHAST_HURT, SoundCategory.MASTER, 1f, 0.5f);
        }
    }

    private static double ease(double t, double from, double to) {
        double f = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return f * f * (3 - 2 * f);
    }

    // 25 s: reka wylazi, krazy i oglada, rozbija podloge, chwyta, podnosi i wciaga pod ziemie
    private void takeByHand(Location fire) {
        final double orbit = 12;
        Location start = core.clone().add(orbit, 0, 0);
        breakGround(start);
        hand = new Hand(start.clone().subtract(0, 14, 0));
        core.getWorld().playSound(start, Sound.ENTITY_WARDEN_EMERGE, 4, 0.5f);
        core.getWorld().playSound(start, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.5f);
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t += 2;
                World w = core.getWorld();
                double angle = ease(t, 90, 280) * Math.PI * 2;
                double dist = orbit;
                double y = -12 + ease(t, 0, 90) * 17; // wylazi wysoko razem z przedramieniem
                float curl = 0.15f, wiggle = (float) Math.sin(t / 8.0) * 0.18f;

                // rozbija piescia podloge
                if (t > 280) {
                    y = 5 + ease(t, 280, 310) * 4 - ease(t, 312, 320) * 9 + ease(t, 334, 360) * 2;
                    dist = orbit - 3 * ease(t, 280, 310);
                    curl = (float) (ease(t, 286, 305) - ease(t, 334, 360));
                    wiggle = 0;
                }
                // atak: doskok, zacisniecie, podniesienie, wciagniecie
                double lift = 0, down = 0;
                if (t >= 370) {
                    dist = 9 - 5.6 * ease(t, 370, 384);
                    y = 7 - 6 * ease(t, 370, 384);
                    curl = (float) ease(t, 382, 396);
                    lift = 5 * ease(t, 400, 430);
                    down = 22 * ease(t, 445, 490);
                    y += lift - down;
                }
                Location at = core.clone().add(Math.cos(angle) * dist, y, Math.sin(angle) * dist);
                at.setPitch(0);
                at.setYaw((float) Math.toDegrees(Math.atan2(Math.cos(angle), -Math.sin(angle)))); // wnetrze dloni do bossa
                hand.update(at, curl, wiggle);
                moveDebris();
                burn(fire);

                Location floor = at.clone();
                floor.setY(core.getY());
                if (t < 400) w.spawnParticle(Particle.BLOCK, floor, 40, 2, 0.3, 2, Material.DIRT.createBlockData());
                w.spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0, 4, 0), 14, 3, 3, 3);
                model.jerk = t >= 384 && t < 445 ? (float) Math.abs(Math.sin(t / 6.0)) : 0;
                model.move(core.clone().add(0, lift - down, 0));
                model.animate(t, 1, false, false, false, -1);

                if (t > 90 && t < 280 && t % 40 == 0) w.playSound(at, Sound.ENTITY_WARDEN_SNIFF, 4, 0.5f);
                if (t == 280) groan();
                if (t == 320) { // uderzenie w podloge
                    breakGround(floor.clone().add(0, -0.3, 0));
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, floor, 8, 3, 0.5, 3, 0, null, true);
                    w.playSound(floor, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.5f);
                    w.playSound(floor, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 4, 0.6f);
                }
                if (t == 370) scream();
                if (t == 396) {
                    w.playSound(core, Sound.ENTITY_IRON_GOLEM_ATTACK, 4, 0.5f);
                    w.spawnParticle(Particle.FLASH, core.clone().add(0, 5, 0), 20, 2, 2, 2, 0, null, true);
                }
                if (t == 420) {
                    for (int i = 0; i < chains.size(); i++) snap(i);
                    scream();
                }
                if (t == 446) {
                    breakGround(core);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, core, 10, 4, 1, 4, 0, null, true);
                    w.playSound(core, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.4f);
                    w.strikeLightningEffect(core);
                }
                if (t >= 500) {
                    broadcast("&dSakura Boss &7został zabrany pod ziemię...");
                    cancel();
                    cleanup();
                }
            }
        }, 0, 2);
    }

    // ---------- teren bossa (rozdzka) ----------
    private boolean inArena(Location l, double margin) {
        Location a = getLoc("teren.p1"), b = getLoc("teren.p2");
        if (a == null || b == null || !l.getWorld().equals(a.getWorld())) return false;
        return l.getX() >= Math.min(a.getX(), b.getX()) - margin && l.getX() <= Math.max(a.getX(), b.getX()) + margin
                && l.getZ() >= Math.min(a.getZ(), b.getZ()) - margin && l.getZ() <= Math.max(a.getZ(), b.getZ()) + margin;
    }

    private boolean hasArena() { return getLoc("teren.p1") != null && getLoc("teren.p2") != null; }

    @EventHandler
    public void onWand(PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta() || e.getClickedBlock() == null
                || !item.getItemMeta().getPersistentDataContainer().has(new NamespacedKey(this, "wand"))
                || !e.getPlayer().hasPermission("sakura.admin")) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        boolean first = e.getAction() == Action.LEFT_CLICK_BLOCK;
        setLoc(first ? "teren.p1" : "teren.p2", e.getClickedBlock().getLocation().add(0.5, 1, 0.5));
        msg(e.getPlayer(), "Zapisano róg " + (first ? "1" : "2") + " terenu bossa."
                + (hasArena() ? " &aTeren gotowy." : ""));
    }

    private void rewards() {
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

    // ---------- topka w miejscu scoreboardu BosyBoard ----------
    private void boards() {
        List<Player> near = hitbox == null || dying ? List.of() : nearby();
        for (UUID id : new ArrayList<>(sidebar)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !near.contains(p)) hideBoard(id);
        }
        if (near.isEmpty()) return;
        List<Map.Entry<UUID, Double>> top = ranking();
        for (Player p : near) {
            // dokladamy wlasny objective do tablicy BosyBoard, zeby go nie nadpisywal
            Scoreboard board = p.getScoreboard();
            if (board == Bukkit.getScoreboardManager().getMainScoreboard()) {
                board = Bukkit.getScoreboardManager().getNewScoreboard();
                p.setScoreboard(board);
            }
            Objective o = board.getObjective("sakura");
            if (o == null) {
                o = board.registerNewObjective("sakura", Criteria.DUMMY, text("&d&l✿ TOPKA BOSSA ✿"));
                o.numberFormat(NumberFormat.blank());
            }
            if (o.getDisplaySlot() != DisplaySlot.SIDEBAR) o.setDisplaySlot(DisplaySlot.SIDEBAR);
            List<String> lines = new ArrayList<>();
            lines.add("&7 ");
            for (int i = 0; i < 5; i++)
                lines.add(i < top.size()
                        ? "&d" + (i + 1) + ". &f" + name(top.get(i).getKey()) + " &7" + top.get(i).getValue().intValue()
                        : "&8" + (i + 1) + ". ---");
            lines.add("&7  ");
            lines.add("&7Twoje dmg: &d" + damage.getOrDefault(p.getUniqueId(), 0.0).intValue());
            for (int i = 0; i < lines.size(); i++) {
                Score score = o.getScore("sak" + i);
                score.setScore(lines.size() - i);
                score.customName(text(lines.get(i)));
            }
            sidebar.add(p.getUniqueId());
        }
    }

    private void hideBoard(UUID id) {
        sidebar.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p == null) return;
        Objective o = p.getScoreboard().getObjective("sakura");
        if (o != null) o.unregister();
        Objective bosy = p.getScoreboard().getObjective("bosy");
        if (bosy != null) bosy.setDisplaySlot(DisplaySlot.SIDEBAR);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        hideBoard(e.getPlayer().getUniqueId());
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
            case "wand" -> {
                if (p == null) break;
                ItemStack wand = new ItemStack(Material.BREEZE_ROD);
                var meta = wand.getItemMeta();
                meta.displayName(text("&dRóżdżka terenu bossa"));
                meta.getPersistentDataContainer().set(new NamespacedKey(this, "wand"),
                        org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
                wand.setItemMeta(meta);
                p.getInventory().addItem(wand);
                msg(s, "Lewy klik: róg 1, prawy klik: róg 2. Boss nie wyjdzie poza ten prostokąt.");
            }
            case "teren" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("usun")) {
                    getConfig().set("teren", null);
                    saveConfig();
                    msg(s, "Usunięto teren.");
                } else msg(s, hasArena() ? "Teren jest ustawiony. /boss teren usun" : "Brak terenu. Użyj /boss wand");
            }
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
            default -> msg(s, "/boss ustaw | wand | teren [usun] | dach | filar <1-4> | spawn <now|5s|5min> | godzina <dodaj|usun> <17:00> | drop <1-3> | usun");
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
