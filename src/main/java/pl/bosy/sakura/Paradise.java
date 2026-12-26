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
        for (double x = -radius; x < radius; x += 5)
            for (double z = -radius; z < radius; z += 5) {
                if (Math.hypot(x + 2.5, z + 2.5) > radius + 2) continue;
                box(r.nextInt(3) == 0 ? Material.CHERRY_LEAVES : Material.PINK_CONCRETE_POWDER,
                        x, -1 - r.nextDouble() * 0.3, z, 5, 1, 5);
            }
        // rzeka i sciezka
        box(Material.PINK_STAINED_GLASS, -radius * .8, 0.05, -4, radius * 1.6, 0.3, 8);
        box(Material.CHERRY_PLANKS, -2, 0.5, -radius * .8, 4, 0.3, radius * 1.6);
        // las wisniowy w trzech pierscieniach
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * 2 * i / 24, d = radius * (0.3 + 0.27 * (i % 3));
            double x = Math.cos(a) * d, z = Math.sin(a) * d, h = 5 + r.nextInt(6);
            box(Material.CHERRY_LOG, x - .6, 0, z - .6, 1.2, h, 1.2);
            box(Material.CHERRY_LEAVES, x - 3, h - 1, z - 3, 6, 2.4, 6);
            box(Material.CHERRY_LEAVES, x - 2, h + 1.4, z - 2, 4, 2, 4);
            if (i % 2 == 0) box(Material.PEARLESCENT_FROGLIGHT, x + 1.5, h - 2.2, z + 1.5, .8, 1, .8);
        }
        // trzy bramy torii na sciezce
        for (int i = -1; i <= 1; i++) {
            double z = i * radius * .45;
            box(Material.STRIPPED_CHERRY_LOG, -5, 0, z, 1.2, 10, 1.2);
            box(Material.STRIPPED_CHERRY_LOG, 3.8, 0, z, 1.2, 10, 1.2);
            box(Material.PINK_CONCRETE, -8, 10, z - .2, 16, 1.2, 1.6);
            box(Material.CHERRY_PLANKS, -6.5, 8, z, 13, .8, 1.2);
        }
        // wielkie drzewo na srodku z boku
        box(Material.CHERRY_LOG, radius * .25, 0, radius * .25, 3, 16, 3);
        box(Material.CHERRY_LEAVES, radius * .25 - 7, 13, radius * .25 - 7, 17, 4, 17);
        box(Material.CHERRY_LEAVES, radius * .25 - 4, 17, radius * .25 - 4, 11, 4, 11);
        // rozowe niebo dookola (zaslania pustke)
        double wall = radius + 2, step = 2 * Math.PI * wall / 36;
        for (int i = 0; i < 36; i++) {
            double a = Math.PI * 2 * i / 36;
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
        base.getWorld().spawnParticle(Particle.CHERRY_LEAVES, base.clone().add(0, 12, 0), 200,
                radius * .6, 5, radius * .6, 0, null, true);
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
