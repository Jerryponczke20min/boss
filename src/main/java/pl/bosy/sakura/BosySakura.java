package pl.bosy.sakura;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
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

    // ---------- resp co kilka dni ----------
    private ZoneId zone() { return ZoneId.of(getConfig().getString("strefa-czasowa", "Europe/Warsaw")); }

    /** Najblizsza godzina respu od teraz (dzis albo jutro). */
    private long firstRespawn() {
        String[] t = getConfig().getString("resp-godzina", "17:35").split(":");
        ZonedDateTime now = ZonedDateTime.now(zone());
        ZonedDateTime next = now.withHour(Integer.parseInt(t[0])).withMinute(Integer.parseInt(t[1]))
                .withSecond(0).withNano(0);
        if (!next.isAfter(now)) next = next.plusDays(1);
        return next.toInstant().toEpochMilli();
    }

    private void checkHours() {
        long next = getConfig().getLong("nastepny-resp", 0);
        if (next == 0) {
            getConfig().set("nastepny-resp", firstRespawn());
            saveConfig();
            return;
        }
        if (System.currentTimeMillis() < next) return;
        // przegapiony termin (serwer wylaczony) tez daje jeden resp
        ZonedDateTime date = java.time.Instant.ofEpochMilli(next).atZone(zone());
        int days = Math.max(1, getConfig().getInt("resp-co-dni", 2));
        while (date.toInstant().toEpochMilli() <= System.currentTimeMillis()) date = date.plusDays(days);
        getConfig().set("nastepny-resp", date.toInstant().toEpochMilli());
        saveConfig();
        if (hitbox == null && !cutscene && getLoc("spawn") != null) startCutscene();
    }

    // ---------- cutscenka ----------
    private void later(BukkitRunnable r, long delay, long period) { tasks.add(r.runTaskTimer(this, delay, period)); }

    private static class Debris {
        BlockDisplay e; Location pos; Vector vel;
    }

    private final List<Entity> leds = new ArrayList<>();
    private final List<Debris> debris = new ArrayList<>();
    private final Set<Location> faked = new HashSet<>();
    private Paradise paradise;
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
        Location ground = s.clone();
        stick(ground);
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
                    breakGround(s, 6, 3);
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
                if (t == 260) { // boss wyszedl - fioletowe swiatla gasna
                    leds.forEach(Entity::remove);
                    leds.clear();
                }
                if (++t > 480) { // wszystko wraca do normy
                    cancel();
                    restoreArena();
                    spawnBoss(emerge);
                }
            }
        }, 0, 1);
        return true;
    }

    private void moveDebris() {
        debris.removeIf(d -> {
            d.vel.setY(d.vel.getY() - 0.035);
            d.pos.add(d.vel);
            d.pos.setYaw(d.pos.getYaw() + 17); // obracaja sie w locie
            d.e.teleport(d.pos);
            if (d.vel.getY() > -1.6) return false;
            d.e.remove();
            return true;
        });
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
        if (t < 260) off = -10 + ease(t, 215, 260) * 12;
        else if (t < 370) {
            off = 2 + (t - 260) / 110.0 * 3 + Math.sin(t * 0.35) * 0.5;
            struggle = (t - 260) / 110f;
        } else off = 5 + ease(t, 370, 400) * 5 - ease(t, 425, 470) * 10;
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
    private void breakGround(Location center, int radius, int depth) {
        World w = center.getWorld();
        int floor = center.getBlockY() - 1;
        int bottom = Math.max(w.getMinHeight() + 1, floor - depth);
        for (int x = -radius; x <= radius; x++)
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z > radius * radius + 1) continue;
                for (int y = floor; y >= bottom; y--) {
                    Block b = w.getBlockAt(center.getBlockX() + x, y, center.getBlockZ() + z);
                    boolean last = y == bottom && depth > 5; // czarne dno glebokiej dziury
                    if (b.getType().isAir() && !last) continue;
                    faked.add(b.getLocation());
                    var data = (last ? Material.BLACK_CONCRETE : y == floor && b.getType().isSolid()
                            ? Material.BARRIER : Material.AIR).createBlockData();
                    viewers(b.getWorld()).forEach(p -> p.sendBlockChange(b.getLocation(), data));
                    if (y != floor || random.nextInt(3) == 0) continue;
                    Debris d = new Debris();
                    d.pos = b.getLocation().add(0, 1, 0);
                    d.vel = new Vector(x * 0.06 + random.nextDouble(-0.15, 0.15), random.nextDouble(0.5, 1.2),
                            z * 0.06 + random.nextDouble(-0.15, 0.15));
                    float size = (float) random.nextDouble(0.5, 1.3);
                    d.e = w.spawn(d.pos, BlockDisplay.class, e -> {
                        e.setBlock(b.getBlockData());
                        e.setPersistent(false);
                        e.setTeleportDuration(2);
                        e.setTransformation(new Transformation(new Vector3f(-size / 2),
                                new Quaternionf().rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, 0),
                                new Vector3f(size), new Quaternionf()));
                    });
                    debris.add(d);
                }
            }
    }

    private List<Player> viewers(World w) {
        Location spawn = getLoc("spawn");
        return w.getPlayers().stream().filter(p -> spawn == null || !spawn.getWorld().equals(w)
                || p.getLocation().distanceSquared(spawn) < 130 * 130).toList();
    }

    private boolean nearPillar(int x, int z) {
        for (int i = 1; i <= 4; i++) {
            Location f = getLoc("filar." + i);
            if (f != null && Math.hypot(x + 0.5 - f.getX(), z + 0.5 - f.getZ()) < 2.8) return true;
        }
        return false;
    }

    /** Znika wszystko (tez polplytki i schody) w walcu; tylko po stronie klienta, filary zostaja. */
    private void destroy(Location center, double radius, int floor, int up, int down) {
        World w = center.getWorld();
        int r = (int) Math.ceil(radius);
        int bottom = Math.max(w.getMinHeight(), floor - down);
        List<Player> viewers = viewers(w);
        for (int x = center.getBlockX() - r; x <= center.getBlockX() + r; x++)
            for (int z = center.getBlockZ() - r; z <= center.getBlockZ() + r; z++) {
                if (Math.hypot(x + 0.5 - center.getX(), z + 0.5 - center.getZ()) > radius || nearPillar(x, z)) continue;
                boolean covered = false;
                for (int y = floor + up; y >= bottom; y--) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.getType().isAir() || !faked.add(b.getLocation())) continue;
                    BlockData hidden = (!covered && y >= floor - 1 && b.getType().isSolid()
                            ? Material.BARRIER : Material.AIR).createBlockData();
                    if (b.getType().isSolid() && y >= floor - 1) covered = true;
                    viewers.forEach(p -> p.sendBlockChange(b.getLocation(), hidden));
                    if (y < floor || debris.size() > 220 || random.nextInt(9) != 0) continue;
                    Debris d = new Debris();
                    d.pos = b.getLocation().add(0.5, 0.5, 0.5);
                    d.vel = new Vector(random.nextDouble(-0.25, 0.25), random.nextDouble(0.3, 0.9),
                            random.nextDouble(-0.25, 0.25));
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
            Map<Location, BlockData> real = new HashMap<>();
            for (Location l : faked)
                if (p.getWorld().equals(l.getWorld())) real.put(l, l.getBlock().getBlockData());
            if (!real.isEmpty()) p.sendMultiBlockChange(real);
            if (darkened.contains(p.getUniqueId())) p.resetPlayerTime();
        }
        faked.clear();
        cave = null;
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
        for (int i = 1; i <= 3; i++) {
            if (!drops(i).isEmpty()) continue;
            int top = i;
            Bukkit.getOnlinePlayers().stream().filter(x -> x.hasPermission("sakura.admin"))
                    .forEach(x -> msg(x, "&cPusta pula dropu TOP " + top + "!"));
        }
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
        if (paradise != null) paradise.remove();
        paradise = null;
        flames.forEach(Entity::remove);
        flames.clear();
        flameSpeed.clear();
        falling.forEach(c -> c.e.remove());
        falling.clear();
        cells.clear();
        spearGrip = null;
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
        stick(core);
        Location visual = core.clone().add(0, walking ? Math.abs(Math.sin(ticks / 5.0)) * 0.15 : 0, 0);
        if (walking && ticks % 16 == 0) { // ciezkie kroki
            core.getWorld().playSound(core, Sound.ENTITY_WARDEN_STEP, 2, 0.6f);
            core.getWorld().spawnParticle(Particle.BLOCK, core, 20, 0.8, 0.1, 0.8,
                    core.clone().subtract(0, 0.2, 0).getBlock().getBlockData());
        }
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

    /** Trzyma stopy na ziemi (schodzi i wchodzi plynnie, tez po polplytkach). */
    private void stick(Location l) {
        World w = l.getWorld();
        for (int y = (int) Math.floor(l.getY()) + 2; y >= (int) Math.floor(l.getY()) - 12; y--) {
            Block b = w.getBlockAt(l.getBlockX(), y, l.getBlockZ());
            if (!b.getType().isSolid()) continue;
            double diff = b.getBoundingBox().getMaxY() - l.getY();
            l.setY(l.getY() + Math.max(-0.6, Math.min(0.6, diff)));
            return;
        }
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
        crawlHome();
    }

    private void crawlHome() {
        Location spawn = getLoc("spawn");
        if (spawn == null) { cleanup(); return; }
        final Location home = spawn.clone();
        stick(home);
        final float face = (float) getConfig().getDouble("spawn-yaw", 0);
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t += 2;
                Vector d = home.toVector().subtract(core.toVector()).setY(0);
                if (d.length() <= 0.6) { // dotarl: obraca sie jak przy /boss ustaw
                    cancel();
                    core = home.clone();
                    core.setYaw(face);
                    core.setPitch(0);
                    model.crawl = 0;
                    finale();
                    return;
                }
                core.setYaw((float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())));
                double pull = 0.12 + 0.22 * Math.max(0, Math.sin(t * 0.25)); // podciaga sie zrywami
                core.add(d.normalize().multiply(Math.min(pull, d.length())));
                stick(core);
                model.crawl = 1;
                model.move(core);
                model.animate(t, 1, false, false, false, -1);
                if (t % 26 == 0) {
                    groan();
                    core.getWorld().spawnParticle(Particle.BLOCK, core, 40, 2, 0.2, 2, Material.PINK_CONCRETE.createBlockData());
                }
                drip(core.clone().add(0, 2, 0));
            }
        }, 0, 2);
    }

    private void finale() {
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
        // caly final trwa tyle sekund, z czego reka zajmuje ostatnie 34 s
        int hang = Math.max(320, getConfig().getInt("final-sekundy", 60) * 20 - 750);
        final double height = getConfig().getDouble("wysokosc-wiszenia", 7);

        Vector front = new Vector(0, 0, 1).rotateAroundY(Math.toRadians(-core.getYaw()));
        Location far = core.clone().add(front.clone().multiply(16));
        final Location target = hasArena() && !inArena(far, -1) ? core.clone().add(front.clone().multiply(9)) : far;
        model.jerk = 0;
        model.move(core);

        later(new BukkitRunnable() {
            int t = 0;
            Location from, end;
            Vector flight;
            @Override public void run() {
                t += 1;
                World w = core.getWorld();
                // 1. zamach (reka do tylu), wyrzut, lot po luku, wbicie z drganiem
                if (t <= 30) {
                    model.throwAngle = (float) (-1.3 * ease(t, 0, 20) + 2.7 * ease(t, 22, 29));
                    if (t % 2 == 0) model.animate(t, 0, false, false, false, -1);
                    if (t == 8) w.playSound(core, Sound.ENTITY_WARDEN_ANGRY, 3, 0.6f);
                }
                if (t == 28) {
                    from = model.grip(core);
                    Vector guess = target.toVector().add(new Vector(0, 6, 0)).subtract(from.toVector());
                    Vector stick = guess.clone().add(new Vector(0, -16, 0)).normalize();
                    end = target.clone().subtract(stick.multiply(7));
                    flight = end.toVector().subtract(from.toVector());
                    model.dropSpear();
                    spear = new Spear(from);
                    w.playSound(core, Sound.ITEM_TRIDENT_THROW, 4, 0.6f);
                    w.playSound(core, Sound.ITEM_TRIDENT_RIPTIDE_3, 3, 0.7f);
                }
                if (t >= 28 && t <= 74) {
                    double f = Math.min(1, (t - 28) / 18.0);
                    Location at = from.clone().add(flight.clone().multiply(f)).add(0, 16 * f * (1 - f), 0);
                    // ostrze zawsze w kierunku lotu
                    Vector tangent = flight.clone().add(new Vector(0, 16 * (1 - 2 * f), 0)).normalize();
                    double wobble = f < 1 ? 0 : Math.sin((t - 46) * 1.4) * 0.09 * Math.max(0, 1 - (t - 46) / 28.0);
                    spear.update(at, new Vector3f((float) (tangent.getX() + wobble), (float) tangent.getY(),
                            (float) tangent.getZ()));
                    if (f < 1) w.spawnParticle(Particle.END_ROD, at, 6, 0.1, 0.1, 0.1, 0.01, null, true);
                }
                if (t == 46) {
                    w.playSound(target, Sound.ITEM_TRIDENT_HIT_GROUND, 4, 0.5f);
                    w.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 3, 0.8f);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, target, 3, 1, 0.3, 1, 0, null, true);
                    w.spawnParticle(Particle.BLOCK, target, 120, 1.5, 0.5, 1.5,
                            target.clone().subtract(0, 1, 0).getBlock().getBlockData());
                    igniteAround(target);
                    Vector last = flight.clone().add(new Vector(0, -16, 0)).normalize();
                    spearGrip = end.clone();
                    spearGround = target.clone();
                    spearDir = new Vector3f((float) last.getX(), (float) last.getY(), (float) last.getZ());
                    spearSpeed = 0;
                }
                if (t > 46 && t % 4 == 0) burn(target);
                moveDebris();
                if (t % 2 != 0) return;

                // 2. pada na kolana, 3. lancuchy spadaja i wciagaja go w gore
                if (t == 32) model.throwAngle = Float.NaN;
                float kneel = Math.max(0, Math.min(1, (t - 50) / 50f));
                double up = height * ease(t, 165, 230);
                Location pos = core.clone().add(0, up + (up >= height ? Math.sin(t / 20.0) * 0.25 : 0), 0);
                int phase = t % 160;
                boolean yank = t > 240 && phase < 40;
                if (t > 30) {
                    model.jerk = yank ? (float) Math.pow(Math.sin(Math.PI * phase / 40.0), 2) : 0;
                    model.move(pos);
                    model.animate(t, kneel, false, false, false, -1);
                }
                if (yank && phase == 8) groan();
                if (t == 100) {
                    for (int i = 0; i < anchors.size(); i++)
                        chains.add(new Chain(anchors.get(i), model.wrist(core.clone().add(0, height, 0), side[i])));
                    w.playSound(core, Sound.ENTITY_WARDEN_DEATH, 4, 0.8f);
                }
                if (t > 100) {
                    double f = ease(t, 100, 150);
                    for (int i = 0; i < chains.size(); i++) {
                        Location top = anchors.get(i);
                        Vector d = model.wrist(pos, side[i]).toVector().subtract(top.toVector()).multiply(f);
                        chains.get(i).set(top, top.clone().add(d));
                    }
                }
                if (t == 150 || t == 166) {
                    w.playSound(core, Sound.BLOCK_ANVIL_LAND, 4, 0.7f);
                    w.playSound(core, Sound.BLOCK_CHAIN_PLACE, 4, 0.5f);
                }
                if (t > 150 && t % 6 == 0) {
                    drip(model.wrist(pos, 0));
                    drip(model.wrist(pos, 1));
                }
                if (t >= hang) {
                    cancel();
                    takeByHand(target, anchors, side, height);
                }
            }
        }, 0, 1);
    }

    private final List<BlockDisplay> flames = new ArrayList<>();
    private Location spearGrip, spearGround;
    private Vector3f spearDir;
    private double spearSpeed;
    private final Map<BlockDisplay, Double> flameSpeed = new HashMap<>();

    /** Plomienie na powierzchni wokol wloczni - niczego nie niszcza. */
    private void igniteAround(Location center) {
        World w = center.getWorld();
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++) {
                if (x * x + z * z > 17 || random.nextInt(3) == 0) continue;
                for (int y = center.getBlockY() + 5; y >= center.getBlockY() - 5; y--) {
                    Block b = w.getBlockAt(center.getBlockX() + x, y, center.getBlockZ() + z);
                    if (!b.getType().isSolid() || faked.contains(b.getLocation())) continue;
                    Location top = new Location(w, b.getX(), b.getBoundingBox().getMaxY(), b.getZ());
                    float size = (float) random.nextDouble(0.9, 1.5);
                    flames.add(w.spawn(top, BlockDisplay.class, d -> {
                        d.setBlock(Material.FIRE.createBlockData());
                        d.setPersistent(false);
                        d.setTeleportDuration(2);
                        d.setBrightness(new Display.Brightness(15, 15));
                        d.setTransformation(new Transformation(new Vector3f((1 - size) / 2, 0, (1 - size) / 2),
                                new Quaternionf(), new Vector3f(size), new Quaternionf()));
                    }));
                    break;
                }
            }
    }

    /** Gdy pod wlocznia albo ogniem znika ziemia, spadaja az do sakura raju. */
    private void fallIntoHole(double deepY) {
        if (spear != null && spearGrip != null) {
            if (spearSpeed == 0) {
                for (int dy = -3; dy <= 0; dy++)
                    if (faked.contains(spearGround.getBlock().getRelative(0, dy, 0).getLocation())) spearSpeed = 0.05;
            }
            if (spearSpeed > 0 && spearGrip.getY() + spearDir.y * 7 > deepY) {
                spearSpeed = Math.min(1.6, spearSpeed + 0.09);
                spearGrip.add(0, -spearSpeed, 0);
                spear.update(spearGrip, spearDir);
                spearGrip.getWorld().spawnParticle(Particle.FLAME, spearGrip, 8, 0.4, 0.8, 0.4, 0.02, null, true);
            }
        }
        for (BlockDisplay f : flames) {
            Location l = f.getLocation();
            if (l.getY() <= deepY) continue;
            boolean noGround = l.getY() < l.getBlockY() + 0.01
                    ? faked.contains(l.getBlock().getRelative(0, -1, 0).getLocation())
                    : faked.contains(l.getBlock().getLocation());
            if (!noGround && !flameSpeed.containsKey(f)) continue;
            double speed = Math.min(1.5, flameSpeed.merge(f, 0.12, Double::sum));
            f.teleport(l.subtract(0, speed, 0));
        }
    }

    // ---------- zawalanie podlogi: kawaly 2x2 spadaja w przepasc ----------
    private record Cell(int x, int z, int at) {}

    private static class Chunk {
        BlockDisplay e; Location pos; double speed;
    }

    private final List<Cell> cells = new ArrayList<>();
    private final List<Chunk> falling = new ArrayList<>();

    private Location cave;
    private int caveY, caveBottom, caveStart;
    private double caveRadius;

    private double depth() { return Math.max(30, getConfig().getDouble("glebokosc-raju", 60)); }

    /** Pod zapadliskiem wycina (wizualnie) wielka jaskinie az do raju, po kilka warstw na raz. */
    private void excavate(World w, int t) {
        if (cave == null || t < caveStart || caveY < caveBottom) return;
        Map<Location, BlockData> changes = new HashMap<>();
        BlockData air = Material.AIR.createBlockData();
        int r = (int) Math.ceil(caveRadius);
        for (int layer = 0; layer < 3 && caveY >= caveBottom; layer++, caveY--)
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    if (x * x + z * z > caveRadius * caveRadius) continue;
                    Block b = w.getBlockAt(cave.getBlockX() + x, caveY, cave.getBlockZ() + z);
                    if (b.getType().isAir() || !faked.add(b.getLocation())) continue;
                    changes.put(b.getLocation(), air);
                }
        if (!changes.isEmpty()) viewers(w).forEach(p -> p.sendMultiBlockChange(changes));
    }

    private void planCollapse(Location center, double radius, int start) {
        cells.clear();
        cave = center.clone();
        caveRadius = radius + 6;
        caveY = center.getBlockY() - 10;
        caveBottom = Math.max(center.getWorld().getMinHeight(), center.getBlockY() - (int) depth() - 4);
        caveStart = start + 20;
        int r = (int) radius;
        for (int x = -r; x <= r; x += 2)
            for (int z = -r; z <= r; z += 2) {
                double dist = Math.hypot(x + 1, z + 1);
                if (dist > radius) continue;
                cells.add(new Cell(center.getBlockX() + x, center.getBlockZ() + z,
                        start + (int) (dist * 3.2) + random.nextInt(12)));
            }
    }

    private void collapse(World w, int t, int floor, double deepY) {
        excavate(w, t);
        List<Player> viewers = viewers(w);
        cells.removeIf(cell -> {
            if (cell.at() > t + 10) return false;
            if (cell.at() > t) { // pekniecia tuz przed oderwaniem
                w.spawnParticle(Particle.BLOCK, new Location(w, cell.x() + 1, floor + 1.1, cell.z() + 1), 4,
                        0.8, 0.05, 0.8, Material.STONE.createBlockData());
                return false;
            }
            BlockData top = null;
            for (int x = cell.x(); x < cell.x() + 2; x++)
                for (int z = cell.z(); z < cell.z() + 2; z++) {
                    if (nearPillar(x, z)) continue;
                    boolean covered = false;
                    for (int y = floor + 5; y >= Math.max(w.getMinHeight(), floor - 8); y--) {
                        Block b = w.getBlockAt(x, y, z);
                        if (b.getType().isAir() || !faked.add(b.getLocation())) continue;
                        if (top == null) top = b.getBlockData();
                        BlockData hidden = (!covered && y >= floor - 1 && b.getType().isSolid()
                                ? Material.BARRIER : Material.AIR).createBlockData();
                        if (b.getType().isSolid() && y >= floor - 1) covered = true;
                        viewers.forEach(p -> p.sendBlockChange(b.getLocation(), hidden));
                    }
                }
            if (top == null) return true;
            Chunk c = new Chunk();
            c.pos = new Location(w, cell.x() + 1, floor, cell.z() + 1);
            BlockData data = top;
            c.e = w.spawn(c.pos, BlockDisplay.class, d -> {
                d.setBlock(data);
                d.setPersistent(false);
                d.setTeleportDuration(2);
                d.setViewRange(4);
                d.setBrightness(new Display.Brightness(13, 13));
                d.setTransformation(new Transformation(new Vector3f(-1, 0, -1), new Quaternionf(),
                        new Vector3f(2, 1.2f, 2), new Quaternionf()));
            });
            after(2, () -> { // powolny obrot podczas spadania
                Quaternionf rot = new Quaternionf().rotateXYZ((float) random.nextDouble(-2, 2),
                        (float) random.nextDouble(-1, 1), (float) random.nextDouble(-2, 2));
                c.e.setInterpolationDelay(0);
                c.e.setInterpolationDuration(50);
                c.e.setTransformation(new Transformation(new Vector3f(-1, -0.6f, -1).rotate(rot), rot,
                        new Vector3f(2, 1.2f, 2), new Quaternionf()));
            });
            falling.add(c);
            return true;
        });
        falling.removeIf(c -> {
            c.speed = Math.min(1.8, c.speed + 0.085); // przyspiesza jak prawdziwy spadek
            c.pos.subtract(0, c.speed, 0);
            c.e.teleport(c.pos);
            if (c.pos.getY() > deepY + 3) return false;
            if (random.nextInt(4) == 0) w.spawnParticle(Particle.CHERRY_LEAVES, c.pos, 12, 1.5, 1, 1.5, 0, null, true);
            c.e.remove();
            return true;
        });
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

    // reka wylazi, krazy, wali piescia w podloge, lapie, silowanie i wciagniecie
    private void takeByHand(Location fire, List<Location> anchors, int[] side, double height) {
        Location start = core.clone().add(12, 0, 0);
        final int floor = core.getBlockY() - 1;
        final double hole = getConfig().getDouble("promien-zapadliska", 20);
        destroy(start, 4.5, floor, 8, 6);
        hand = new Hand(start.clone().subtract(0, 16, 0));
        core.getWorld().playSound(start, Sound.ENTITY_WARDEN_EMERGE, 4, 0.5f);
        core.getWorld().playSound(start, Sound.ENTITY_GENERIC_EXPLODE, 4, 0.5f);
        later(new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t += 2;
                World w = core.getWorld();
                double angle = ease(t, 90, 240) * Math.PI * 2;
                double dist = 12 + 6 * ease(t, 240, 290) - 14.4 * ease(t, 390, 420);
                double y = -16 + 21 * ease(t, 0, 90);
                float curl = 0.15f, wiggle = (float) Math.sin(t / 8.0) * 0.18f;
                // zamach ramieniem i uderzenie piescia
                float tilt = (float) (-0.45 * ease(t, 270, 304) + 2.1 * ease(t, 308, 318) - 1.65 * ease(t, 356, 390));
                if (t > 260 && t < 390) {
                    curl = (float) (ease(t, 262, 292) - ease(t, 360, 385));
                    wiggle = 0;
                }
                double bossY = height;
                float fight = 0;
                if (t >= 390) {
                    y = 5 + (height - 4) * ease(t, 390, 420);
                    curl = (float) ease(t, 420, 434);
                    wiggle = 0;
                }
                if (t >= 434) {
                    fight = 1;
                    // trzy szarpniecia: reka ciagnie w dol, boss wyrywa sie w gore
                    double pull = 0;
                    if (t < 560) {
                        int tug = (t - 434) / 42;
                        double f = ((t - 434) % 42) / 42.0;
                        pull = tug * 1.2 + (f < 0.6 ? 4 * Math.sin(f / 0.6 * Math.PI / 2)
                                : 4 - 2.8 * (f - 0.6) / 0.4);
                    } else {
                        pull = 3.6 - 3 * ease(t, 560, 590) + (depth() + 8) * ease(t, 600, 690);
                        if (t > 600) fight = 0.6f;
                    }
                    y -= pull;
                    bossY -= pull;
                }
                Location at = core.clone().add(Math.cos(angle) * dist, y, Math.sin(angle) * dist);
                float yaw = (float) Math.atan2(-Math.cos(angle), -Math.sin(angle)); // wnetrze dloni do bossa
                hand.update(at, yaw, curl, wiggle, tilt);
                moveDebris();
                if (t < 500) burn(fire);
                // reka rozwala wszystko na drodze - zostaje row w kolko
                if (t < 318 && t % 4 == 0) destroy(at, 4.2, floor, 8, 5);
                // po uderzeniu zapada sie cala podloga, od srodka na zewnatrz
                if (t >= 318) {
                    collapse(w, t, floor, core.getY() - depth());
                    if (t < 400 && t % 8 == 0) {
                        w.playSound(core, Sound.ENTITY_GENERIC_EXPLODE, 3, 0.5f);
                        w.playSound(core, Sound.BLOCK_DEEPSLATE_BREAK, 4, 0.5f);
                    }
                }
                fallIntoHole(core.getY() - depth());
                if (paradise != null && t % 8 == 0) paradise.petals();

                Location pos = core.clone().add(0, bossY, 0);
                model.jerk = 0;
                model.fight = t >= 280 && t < 390 ? 0.35f : fight;
                model.move(pos);
                model.animate(t, 1, false, false, false, -1);
                // lancuchy napinaja sie miedzy filarami a nadgarstkami
                for (int i = 0; i < chains.size(); i++) {
                    if (chains.get(i).links.isEmpty()) continue;
                    chains.get(i).set(anchors.get(i), model.wrist(pos, side[i]));
                }

                Location floor = at.clone();
                floor.setY(core.getY());
                if (t < 100) w.spawnParticle(Particle.BLOCK, floor, 50, 2.5, 0.3, 2.5, Material.DIRT.createBlockData());
                w.spawnParticle(Particle.CHERRY_LEAVES, pos.clone().add(0, 4, 0), 14, 3, 3, 3);
                if (t > 90 && t < 240 && t % 40 == 0) w.playSound(at, Sound.ENTITY_WARDEN_SNIFF, 4, 0.5f);

                // uderzenie piescia: fala, krater, gruz
                Location impact = core.clone().add(Math.cos(angle) * (dist - 13), 0, Math.sin(angle) * (dist - 13));
                if (t == 318) {
                    paradise = new Paradise(core.clone().subtract(0, depth(), 0), hole + 2, depth() - 10);
                    planCollapse(core, hole, t);
                    w.spawnParticle(Particle.FLASH, impact.clone().add(0, 2, 0), 30, 2, 1, 2, 0, null, true);
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, impact, 12, 4, 0.5, 4, 0, null, true);
                    w.playSound(impact, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 5, 0.5f);
                    w.playSound(impact, Sound.ENTITY_GENERIC_EXPLODE, 5, 0.4f);
                    nearby().forEach(p -> p.setVelocity(p.getVelocity().setY(0.55)));
                }
                if (t >= 318 && t <= 348) {
                    double r = (t - 316) * 0.6;
                    for (double a = 0; a < Math.PI * 2; a += 0.6 / r) {
                        Location l = impact.clone().add(Math.cos(a) * r, 0.3, Math.sin(a) * r);
                        w.spawnParticle(Particle.BLOCK, l, 3, 0.2, 0.4, 0.2, Material.STONE.createBlockData());
                        dust(l, Color.fromRGB(255, 80, 190), 3f, 1, 0.1);
                    }
                }

                if (t == 390) scream();
                if (t == 434) {
                    w.playSound(pos, Sound.ENTITY_IRON_GOLEM_ATTACK, 5, 0.5f);
                    w.spawnParticle(Particle.FLASH, pos.clone().add(0, 5, 0), 20, 2, 2, 2, 0, null, true);
                }
                if (t >= 434 && t < 560) {
                    if (t % 6 == 0) for (Chain c : chains)
                        if (!c.links.isEmpty())
                            w.spawnParticle(Particle.CRIT, c.links.get(c.links.size() - 1).getLocation(), 15, 0.4, 0.4, 0.4, 0.3);
                    if ((t - 434) % 42 == 0) {
                        groan();
                        w.playSound(pos, Sound.BLOCK_CHAIN_BREAK, 5, 0.5f);
                        w.playSound(pos, Sound.ENTITY_RAVAGER_ROAR, 4, 0.8f);
                    }
                }
                // po kazdym szarpnieciu pekaja kolejne lancuchy
                if (t == 474) snap(0);
                if (t == 516) { snap(1); scream(); }
                if (t == 558) for (int i = 2; i < chains.size(); i++) snap(i);
                if (t == 600) {
                    scream();
                    w.playSound(core, Sound.ENTITY_WARDEN_DIG, 5, 0.6f);
                }
                if (t > 600 && t < 690) {
                    w.spawnParticle(Particle.CHERRY_LEAVES, pos, 80, 4, 5, 4, 0, null, true);
                }
                if (t == 690) {
                    w.spawnParticle(Particle.FLASH, core.clone().subtract(0, 20, 0), 40, 5, 2, 5, 0, null, true);
                    w.spawnParticle(Particle.CHERRY_LEAVES, core.clone().subtract(0, 15, 0), 900, 8, 8, 8, 0, null, true);
                    w.playSound(core, Sound.ENTITY_GENERIC_EXPLODE, 5, 0.4f);
                    w.strikeLightningEffect(core);
                }
                if (t >= 750) {
                    broadcast("&dSakura Boss &7został zabrany do sakura raju...");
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
            ItemStack item = roll(i + 1);
            if (item == null) continue;
            if (p == null) { at.getWorld().dropItemNaturally(at, item); continue; }
            p.getInventory().addItem(item).values()
                    .forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
        }
    }

    // ---------- dropy z procentami: kazdy z top 3 dostaje jeden item ----------
    private List<ItemStack> drops(int top) {
        List<ItemStack> list = new ArrayList<>();
        for (Object o : getConfig().getList("drop.top" + top, List.of()))
            if (o instanceof ItemStack i) list.add(i.clone());
        return list;
    }

    private List<Double> chances(int top, int size) {
        List<Double> list = new ArrayList<>(getConfig().getDoubleList("drop-szansa.top" + top));
        while (list.size() < size) list.add(10.0);
        return new ArrayList<>(list.subList(0, size));
    }

    private void saveDrops(int top, List<ItemStack> items, List<Double> chances) {
        getConfig().set("drop.top" + top, items);
        getConfig().set("drop-szansa.top" + top, chances);
        saveConfig();
    }

    /** Losuje dokladnie jeden item; procenty sa przeliczane proporcjonalnie. */
    private ItemStack roll(int top) {
        List<ItemStack> items = drops(top);
        if (items.isEmpty()) return null;
        List<Double> chance = chances(top, items.size());
        double sum = chance.stream().mapToDouble(Double::doubleValue).sum();
        if (sum <= 0) return items.get(random.nextInt(items.size()));
        double r = random.nextDouble() * sum;
        for (int i = 0; i < items.size(); i++) {
            r -= chance.get(i);
            if (r < 0) return items.get(i);
        }
        return items.get(items.size() - 1);
    }

    private void openDrops(Player p, int top) {
        DropMenu m = new DropMenu(top);
        m.inv = Bukkit.createInventory(m, 27, text("&8Drop dla TOP " + top));
        fillDrops(m);
        p.openInventory(m.inv);
    }

    private void fillDrops(DropMenu m) {
        m.inv.clear();
        List<ItemStack> items = drops(m.top);
        List<Double> chance = chances(m.top, items.size());
        double sum = chance.stream().mapToDouble(Double::doubleValue).sum();
        for (int i = 0; i < Math.min(27, items.size()); i++) {
            ItemStack icon = items.get(i).clone();
            var meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            double real = sum > 0 ? chance.get(i) * 100 / sum : 100.0 / items.size();
            lore.add(text("&dUstawione: " + Math.round(chance.get(i)) + "% &7(razem w puli: " + Math.round(sum) + "%)"));
            lore.add(text("&aFaktyczna szansa: " + String.format("%.1f", real) + "%"));
            lore.add(text("&7Lewy +5, prawy -5, z Shift po 1"));
            lore.add(text("&cQ - usuń"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            m.inv.setItem(i, icon);
        }
    }

    @EventHandler
    public void onDropClick(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof DropMenu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("sakura.admin")) return;
        List<ItemStack> items = drops(m.top);
        List<Double> chance = chances(m.top, items.size());
        int slot = e.getRawSlot();
        if (slot >= 27) { // klik w swoim ekwipunku dodaje kopie itemu
            ItemStack clicked = e.getCurrentItem();
            if (clicked == null || clicked.getType().isAir() || items.size() >= 27) return;
            items.add(clicked.clone());
            chance.add(10.0);
        } else {
            if (slot < 0 || slot >= items.size()) return;
            var click = e.getClick();
            if (click == org.bukkit.event.inventory.ClickType.DROP
                    || click == org.bukkit.event.inventory.ClickType.CONTROL_DROP) {
                items.remove(slot);
                chance.remove(slot);
            } else {
                double step = e.isShiftClick() ? 1 : 5;
                if (e.isRightClick()) step = -step;
                else if (!e.isLeftClick()) return;
                chance.set(slot, Math.max(1, Math.min(100, chance.get(slot) + step)));
            }
        }
        saveDrops(m.top, items, chance);
        fillDrops(m);
    }

    @EventHandler
    public void onDropDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof DropMenu) e.setCancelled(true);
    }

    private void dropCommand(Player p, String[] a) {
        if (a.length == 2 && a[1].matches("[1-3]")) { openDrops(p, Integer.parseInt(a[1])); return; }
        if (a.length == 4 && a[1].equalsIgnoreCase("dodaj") && a[2].matches("(?i)top[1-3]")
                && a[3].matches("\\d{1,3}%?")) {
            int top = a[2].charAt(3) - '0';
            int percent = Integer.parseInt(a[3].replace("%", ""));
            ItemStack hand = p.getInventory().getItemInMainHand();
            List<ItemStack> items = drops(top);
            if (percent < 1 || percent > 100 || hand.getType().isAir() || items.size() >= 27) {
                msg(p, "Weź item do ręki i podaj 1-100 (maks. 27 itemów w puli).");
                return;
            }
            List<Double> chance = chances(top, items.size());
            items.add(hand.clone());
            chance.add((double) percent);
            saveDrops(top, items, chance);
            msg(p, "Dodano do TOP " + top + " z szansą " + percent + "%.");
            return;
        }
        msg(p, "/boss drop <1|2|3> albo /boss drop dodaj <top1|top2|top3> <procent>");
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
            case "ustaw" -> { if (p != null) { getConfig().set("spawn-yaw", p.getLocation().getYaw());
                setLoc("spawn", p.getLocation()); msg(s, "Ustawiono spawn bossa. Na koniec będzie patrzył tam, gdzie Ty teraz."); } }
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
            case "raj" -> { // podglad sakura raju na 60 sekund
                if (p == null) break;
                if (hitbox != null || cutscene) { msg(s, "Poczekaj, aż boss zniknie."); break; }
                if (paradise != null) paradise.remove();
                Paradise preview = new Paradise(p.getLocation().add(0, 1, 0),
                        getConfig().getDouble("promien-zapadliska", 20) + 10, 30);
                paradise = preview;
                later(new BukkitRunnable() {
                    int t = 0;
                    @Override public void run() {
                        preview.petals();
                        if ((t += 8) < 1200) return;
                        cancel();
                        preview.remove();
                        if (paradise == preview) paradise = null;
                    }
                }, 0, 8);
                msg(s, "Podgląd raju na 60 s. /boss usun usuwa od razu.");
            }
            case "zawal" -> { // test zapadliska i raju na 40 sekund
                Location spawn = getLoc("spawn");
                if (spawn == null) { msg(s, "Najpierw /boss ustaw."); break; }
                if (hitbox != null || cutscene) { msg(s, "Poczekaj, aż boss zniknie."); break; }
                cleanup();
                chunks(true);
                double hole = getConfig().getDouble("promien-zapadliska", 20);
                int floor = spawn.getBlockY() - 1;
                paradise = new Paradise(spawn.clone().subtract(0, depth(), 0), hole + 2, depth() - 10);
                planCollapse(spawn, hole, 40);
                later(new BukkitRunnable() {
                    int t = 0;
                    @Override public void run() {
                        t += 2;
                        collapse(spawn.getWorld(), t, floor, spawn.getY() - depth());
                        if (t % 8 == 0) paradise.petals();
                        if (t >= 800) cleanup();
                    }
                }, 0, 2);
                msg(s, "Test: podłoga zawali się za 2 s i wróci po 40 s. /boss usun przywraca od razu.");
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
                if (a.length == 2 && a[1].matches("([01]?\\d|2[0-3]):[0-5]\\d")) {
                    getConfig().set("resp-godzina", a[1]);
                    getConfig().set("nastepny-resp", firstRespawn());
                    saveConfig();
                }
                msg(s, "Resp co " + getConfig().getInt("resp-co-dni", 2) + " dni o "
                        + getConfig().getString("resp-godzina", "17:35"));
            }
            case "czas" -> {
                long left = Math.max(0, getConfig().getLong("nastepny-resp", 0) - System.currentTimeMillis()) / 60_000;
                msg(s, "Następny resp za " + left / 1440 + " d " + left % 1440 / 60 + " h " + left % 60 + " min");
            }
            case "drop" -> {
                if (p == null) { msg(s, "Tylko w grze."); break; }
                dropCommand(p, a);
            }
            default -> msg(s, "/boss ustaw | raj | zawal | wand | teren [usun] | dach | filar <1-4> | spawn <now|5s|5min> | godzina <17:35> | czas | drop <1-3> | drop dodaj <top1-3> <procent> | usun");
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
