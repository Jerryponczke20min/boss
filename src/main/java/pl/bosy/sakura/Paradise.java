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

/** Sakura raj widoczny na dnie dziury. Same BlockDisplay, mapa bez zmian. */
class Paradise {
    private final List<BlockDisplay> parts = new ArrayList<>();
    private final Location base;
    private final double radius;

    Paradise(Location base, double radius, double wallHeight) {
        this.base = base.clone();
        this.base.setYaw(0);
        this.base.setPitch(0);
        this.radius = radius;
        Random r = new Random();
        // laka: rozowe platki
        for (double x = -radius; x < radius; x += 4)
            for (double z = -radius; z < radius; z += 4)
                box(r.nextInt(3) == 0 ? Material.CHERRY_LEAVES : Material.PINK_CONCRETE_POWDER,
                        x, -1 - r.nextDouble() * 0.3, z, 4, 1, 4);
        // staw i sciezka
        box(Material.PINK_STAINED_GLASS, -radius * .45, 0.05, -3, radius * .9, 0.3, 6);
        box(Material.CHERRY_PLANKS, -1.5, 0.4, -radius * .8, 3, 0.3, radius * 1.6);
        // drzewa wisniowe
        for (int i = 0; i < 9; i++) {
            double a = Math.PI * 2 * i / 9, d = radius * (0.55 + 0.25 * (i % 2));
            double x = Math.cos(a) * d, z = Math.sin(a) * d, h = 4 + r.nextInt(4);
            box(Material.CHERRY_LOG, x - .5, 0, z - .5, 1, h, 1);
            box(Material.CHERRY_LEAVES, x - 2.5, h - 1, z - 2.5, 5, 2, 5);
            box(Material.CHERRY_LEAVES, x - 1.5, h + 1, z - 1.5, 3, 1.6, 3);
            box(Material.PEARLESCENT_FROGLIGHT, x + 1, h - 2, z + 1, .6, .8, .6);
        }
        // brama torii
        box(Material.STRIPPED_CHERRY_LOG, -4, 0, radius * .35, 1, 8, 1);
        box(Material.STRIPPED_CHERRY_LOG, 3, 0, radius * .35, 1, 8, 1);
        box(Material.PINK_CONCRETE, -6, 8, radius * .35 - .2, 12, 1, 1.4);
        box(Material.CHERRY_PLANKS, -5, 6.2, radius * .35, 10, .7, 1);
        // rozowe niebo dookola (zaslania pustke)
        double wall = radius + 2, step = 2 * Math.PI * wall / 24;
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * 2 * i / 24;
            Quaternionf turn = new Quaternionf().rotateY((float) (-a + Math.PI / 2));
            Vector3f size = new Vector3f((float) step + .2f, (float) wallHeight, .5f);
            Vector3f corner = new Vector3f((float) (Math.cos(a) * wall), -1, (float) (Math.sin(a) * wall))
                    .sub(new Vector3f(size.x / 2, 0, size.z / 2).rotate(turn));
            add(i % 3 == 0 ? Material.MAGENTA_CONCRETE : Material.PINK_CONCRETE, corner, turn, size);
        }
    }

    private void box(Material m, double x, double y, double z, double w, double h, double d) {
        add(m, new Vector3f((float) x, (float) y, (float) z), new Quaternionf(),
                new Vector3f((float) w, (float) h, (float) d));
    }

    private void add(Material m, Vector3f corner, Quaternionf rot, Vector3f size) {
        parts.add(base.getWorld().spawn(base, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setViewRange(5);
            b.setBrightness(new Display.Brightness(15, 15));
            b.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
        }));
    }

    void petals() {
        base.getWorld().spawnParticle(Particle.CHERRY_LEAVES, base.clone().add(0, 8, 0), 60,
                radius * .6, 3, radius * .6, 0, null, true);
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
