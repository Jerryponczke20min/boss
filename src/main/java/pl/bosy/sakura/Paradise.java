package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Sakura raj na dnie dziury. Same BlockDisplay, mapa bez zmian. */
class Paradise {
    private final List<BlockDisplay> parts = new ArrayList<>();
    private final Location base;
    private final double radius;
    private final Random r = new Random(7); // staly uklad: za kazdym razem ten sam ogrod

    Paradise(Location at, double radius, double wallHeight) {
        this.base = at.clone();
        this.base.setYaw(0);
        this.base.setPitch(0);
        this.radius = radius;
        ground();
        river();
        bridge();
        pagoda(0, -radius * .55);
        torii(radius * .15, 1);
        torii(radius * .42, .8);
        torii(radius * .65, .65);
        // gaj wisniowy: dwa pierscienie drzew roznej wielkosci
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * (i + .5) / 16;
            double d = radius * (i % 2 == 0 ? .55 : .82);
            double x = Math.cos(a) * d, z = Math.sin(a) * d;
            if (Math.abs(x) < 6 || (x > -6 && z < 0 && Math.abs(x) < 9)) continue; // wolna sciezka i pagoda
            tree(x, 0, z, 4 + r.nextInt(4), 1 + r.nextDouble() * .3);
        }
        tree(radius * .45, 0, radius * .25, 11, 2.1); // wielkie swiete drzewo
        // latarnie wzdluz sciezki
        for (double z = -radius * .3; z < radius * .8; z += 6)
            for (int s = -1; s <= 1; s += 2) lantern(s * 3.6, z);
        island(-radius * .6, 9, -radius * .2, 4);
        island(radius * .55, 13, -radius * .45, 3);
        island(-radius * .35, 16, radius * .5, 3);
        sky(wallHeight);
    }

    private double riverZ(double x) { return Math.sin(x / 7.0) * 4 + radius * .02; }

    private void ground() {
        Material[] mats = {Material.MOSS_BLOCK, Material.MOSS_BLOCK, Material.PINK_CONCRETE_POWDER, Material.CHERRY_LEAVES};
        for (double x = -radius; x < radius; x += 3)
            for (double z = -radius; z < radius; z += 3) {
                double cx = x + 1.5, cz = z + 1.5;
                if (Math.hypot(cx, cz) > radius + 1 || Math.abs(cz - riverZ(cx)) < 3) continue;
                double hill = Math.max(0, Math.hypot(cx, cz) - radius * .7) * .22; // wzgorza na brzegu
                box(mats[r.nextInt(mats.length)], x, -2 + hill, z, 3, 2, 3);
                if (r.nextInt(3) == 0) // dywan z platkow i kwiaty
                    box(r.nextInt(4) == 0 ? Material.PINK_TULIP : Material.PINK_PETALS,
                            x + r.nextDouble(), hill, z + r.nextDouble(), 1.4, 1.4, 1.4);
            }
    }

    private void river() {
        for (double x = -radius; x < radius; x += 2) {
            double z = riverZ(x + 1);
            glow(Material.LIGHT_BLUE_CONCRETE, x, -2, z - 3, 2, 1.2, 6);
            box(Material.PINK_STAINED_GLASS, x, -.8, z - 3, 2, .5, 6);
            if (r.nextInt(3) == 0) box(Material.LILY_PAD, x, -.25, z - 2 + r.nextDouble() * 3, 1.3, 1, 1.3);
            if (r.nextInt(4) == 0) // karpie
                glow(Material.ORANGE_CONCRETE, x + .5, -.75, z - 2 + r.nextDouble() * 4, .9, .2, .35);
        }
    }

    private void bridge() {
        double mid = riverZ(0);
        for (int i = -6; i <= 6; i++) {
            double y = 2.4 * (1 - (i * i) / 36.0) - .2;
            box(Material.CHERRY_PLANKS, -2.5, y, mid + i - .5, 5, .5, 1.1);
            for (int s = -1; s <= 1; s += 2) {
                box(Material.STRIPPED_CHERRY_LOG, s * 2.5 - .2, y + 1.3, mid + i - .5, .4, .3, 1.1);
                if (i % 3 == 0) box(Material.STRIPPED_CHERRY_LOG, s * 2.5 - .25, y, mid + i - .25, .5, 1.6, .5);
            }
        }
        for (double z = -radius * .42; z < radius * .85; z += 2) // sciezka
            if (Math.abs(z + 1 - mid) > 6) box(Material.CHERRY_PLANKS, -2.2, .05, z, 4.4, .2, 1.8);
    }

    private void pagoda(double x, double z) {
        box(Material.SMOOTH_QUARTZ, x - 6, 0, z - 6, 12, 1, 12);
        double y = 1;
        for (int floor = 0; floor < 4; floor++) {
            double w = 7.5 - floor * 1.5;
            box(Material.STRIPPED_CHERRY_WOOD, x - w / 2, y, z - w / 2, w, 3, w);
            glow(Material.PEARLESCENT_FROGLIGHT, x - .7, y + .6, z + w / 2 - .05, 1.4, 1.7, .15); // okno
            double roof = w + 4;
            box(Material.CHERRY_PLANKS, x - roof / 2, y + 3, z - roof / 2, roof, .45, roof);
            box(Material.PINK_TERRACOTTA, x - roof / 2 + .8, y + 3.45, z - roof / 2 + .8, roof - 1.6, .45, roof - 1.6);
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sz = -1; sz <= 1; sz += 2) // podwiniete rogi dachu
                    box(Material.CHERRY_PLANKS, x + sx * roof / 2 - .35, y + 3.25, z + sz * roof / 2 - .35, .7, .8, .7);
            y += 3.9;
        }
        box(Material.GOLD_BLOCK, x - .3, y, z - .3, .6, 3, .6);
        glow(Material.PEARLESCENT_FROGLIGHT, x - .7, y + 3, z - .7, 1.4, 1.4, 1.4);
    }

    private void torii(double z, double s) {
        for (int side = -1; side <= 1; side += 2) {
            box(Material.STRIPPED_CHERRY_LOG, side * 4.4 * s - .5 * s, 0, z - .5 * s, s, 9 * s, s);
            box(Material.PINK_TERRACOTTA, side * 6.6 * s - .8 * s, 9.9 * s, z - .7 * s, 1.6 * s, .9 * s, 1.4 * s);
        }
        box(Material.CHERRY_PLANKS, -5.6 * s, 7 * s, z - .35 * s, 11.2 * s, .7 * s, .7 * s);
        box(Material.PINK_CONCRETE, -6.6 * s, 9 * s, z - .6 * s, 13.2 * s, .9 * s, 1.2 * s);
        glow(Material.PEARLESCENT_FROGLIGHT, -.6 * s, 7.7 * s, z - .4 * s, 1.2 * s, 1.3 * s, .8 * s);
    }

    /** Pien, ukosne galezie, korona z wielu malych kep i zwisajace pnacza. */
    private void tree(double x, double y, double z, double h, double s) {
        line(Material.CHERRY_LOG, x, y, z, x + .6 * s, y + h * .6, z, s);
        line(Material.CHERRY_LOG, x + .6 * s, y + h * .6, z, x, y + h, z + .4 * s, s * .75);
        for (int b = 0; b < 4; b++) {
            double a = Math.PI / 2 * b + r.nextDouble();
            double bx = x + Math.cos(a) * 3 * s, bz = z + Math.sin(a) * 3 * s, by = y + h * (.8 + r.nextDouble() * .3);
            line(Material.CHERRY_LOG, x + .4 * s, y + h * .55, z, bx, by, bz, s * .4);
            leaves(bx, by + .5, bz, 2.2 * s, 6);
        }
        leaves(x, y + h + s, z, 3 * s, 10);
    }

    private void leaves(double x, double y, double z, double spread, int count) {
        for (int i = 0; i < count; i++) {
            double size = 1.4 + r.nextDouble() * spread * .35;
            double dx = (r.nextDouble() - .5) * spread * 1.7, dz = (r.nextDouble() - .5) * spread * 1.7;
            double dy = (r.nextDouble() - .5) * spread * .7;
            box(Material.CHERRY_LEAVES, x + dx - size / 2, y + dy - size / 2, z + dz - size / 2, size, size * .8, size);
            if (i % 4 == 0) // zwisajace kwiaty
                box(Material.CHERRY_LEAVES, x + dx, y + dy - size / 2 - 2, z + dz, .35, 2, .35);
        }
    }

    private void lantern(double x, double z) {
        if (Math.abs(z - riverZ(x)) < 7) return;
        box(Material.STRIPPED_CHERRY_LOG, x - .15, 0, z - .15, .3, 2.2, .3);
        glow(Material.PEARLESCENT_FROGLIGHT, x - .35, 2.2, z - .35, .7, .8, .7);
        box(Material.CHERRY_PLANKS, x - .55, 3, z - .55, 1.1, .2, 1.1);
    }

    /** Latajaca wysepka z drzewkiem i wodospadem. */
    private void island(double x, double y, double z, double size) {
        for (int i = 0; i < 4; i++) {
            double w = (size - i * size / 4.5) * 2;
            box(i == 0 ? Material.MOSS_BLOCK : Material.PINK_TERRACOTTA, x - w / 2, y - i * 1.1, z - w / 2, w, 1.1, w);
        }
        tree(x - 1, y + 1, z, 3, .7);
        glow(Material.LIGHT_BLUE_STAINED_GLASS, x + size - .6, -.5, z, .8, y + 1.4, 1.2);
    }

    /** Niebo jak o zachodzie: pasy od magenty przez roz do bieli + chmury. */
    private void sky(double height) {
        Material[] bands = {Material.MAGENTA_CONCRETE, Material.PINK_CONCRETE, Material.PINK_CONCRETE_POWDER,
                Material.WHITE_CONCRETE_POWDER};
        double wall = radius + 2, step = 2 * Math.PI * wall / 40, band = height / bands.length;
        for (int i = 0; i < 40; i++) {
            double a = Math.PI * 2 * i / 40;
            Quaternionf turn = new Quaternionf().rotateY((float) (-a + Math.PI / 2));
            for (int k = 0; k < bands.length; k++) {
                Vector3f size = new Vector3f((float) step + .2f, (float) band, .5f);
                Vector3f corner = new Vector3f((float) (Math.cos(a) * wall), (float) (k * band - 2),
                        (float) (Math.sin(a) * wall)).sub(new Vector3f(size.x / 2, 0, size.z / 2).rotate(turn));
                add(bands[k], corner, turn, size, true);
            }
        }
        for (int i = 0; i < 10; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = radius * (.6 + r.nextDouble() * .3);
            box(Material.WHITE_STAINED_GLASS, Math.cos(a) * d, height * .6 + r.nextDouble() * 4, Math.sin(a) * d,
                    4 + r.nextInt(4), 1.2, 3);
        }
    }

    private void line(Material m, double ax, double ay, double az, double bx, double by, double bz, double thick) {
        Vector3f dir = new Vector3f((float) (bx - ax), (float) (by - ay), (float) (bz - az));
        Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(dir).normalize());
        Vector3f size = new Vector3f((float) thick, dir.length(), (float) thick);
        Vector3f corner = new Vector3f((float) (ax + bx) / 2, (float) (ay + by) / 2, (float) (az + bz) / 2)
                .sub(new Vector3f(size).mul(.5f).rotate(rot));
        add(m, corner, rot, size, true);
    }

    private void box(Material m, double x, double y, double z, double w, double h, double d) {
        add(m, new Vector3f((float) x, (float) y, (float) z), new Quaternionf(),
                new Vector3f((float) w, (float) h, (float) d), false);
    }

    private void glow(Material m, double x, double y, double z, double w, double h, double d) {
        add(m, new Vector3f((float) x, (float) y, (float) z), new Quaternionf(),
                new Vector3f((float) w, (float) h, (float) d), true);
    }

    private void add(Material m, Vector3f corner, Quaternionf rot, Vector3f size, boolean full) {
        parts.add(base.getWorld().spawn(base, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setViewRange(5);
            // lekkie cieniowanie zamiast plaskiego swiatla
            int light = full ? 15 : 13;
            b.setBrightness(new Display.Brightness(light, light));
            b.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
        }));
    }

    /** Spadajace platki i swietliki - wywolywac co kilka tickow. */
    void petals() {
        World w = base.getWorld();
        w.spawnParticle(Particle.CHERRY_LEAVES, base.clone().add(0, 14, 0), 250, radius * .5, 5, radius * .5, 0, null, true);
        w.spawnParticle(Particle.END_ROD, base.clone().add(0, 5, 0), 30, radius * .45, 3, radius * .45, 0.01, null, true);
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
