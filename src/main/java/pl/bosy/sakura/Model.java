package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Model 3D z BlockDisplay. Przod to +Z, punkt (0,0,0) to stopy. */
class Model {
    private final List<BlockDisplay> parts = new ArrayList<>();

    Model(Location at) {
        Material kimono = Material.PINK_CONCRETE, dark = Material.PURPLE_TERRACOTTA,
                light = Material.CHERRY_PLANKS, skin = Material.WHITE_TERRACOTTA,
                hair = Material.PINK_WOOL, leaves = Material.CHERRY_LEAVES,
                wood = Material.STRIPPED_CHERRY_LOG, glow = Material.PEARLESCENT_FROGLIGHT;
        // nogi
        box(at, dark, -0.25, 0.45, 0, 0.3, 0.9, 0.3, 0);
        box(at, dark, 0.25, 0.45, 0, 0.3, 0.9, 0.3, 0);
        // dol kimona (rozszerzany)
        box(at, kimono, 0, 0.85, 0, 1.7, 0.35, 1.0, 0);
        box(at, kimono, 0, 1.2, 0, 1.4, 0.4, 0.85, 0);
        box(at, dark, 0, 1.55, 0, 1.1, 0.35, 0.7, 0);
        box(at, light, 0, 1.05, 0.48, 0.45, 0.9, 0.1, 0);
        box(at, leaves, -0.95, 0.75, -0.1, 0.45, 0.25, 0.9, 25);
        box(at, leaves, 0.95, 0.75, -0.1, 0.45, 0.25, 0.9, -25);
        // tulow, pas
        box(at, kimono, 0, 2.15, 0, 0.9, 0.85, 0.5, 0);
        box(at, Material.CRYING_OBSIDIAN, 0, 1.78, 0, 1.0, 0.25, 0.6, 0);
        box(at, glow, 0, 1.78, 0.32, 0.25, 0.25, 0.08, 45);
        box(at, light, -0.15, 2.3, 0.27, 0.18, 0.65, 0.06, -20);
        box(at, light, 0.15, 2.3, 0.27, 0.18, 0.65, 0.06, 20);
        // rece i szerokie rekawy
        for (int s = -1; s <= 1; s += 2) {
            box(at, light, s * 0.75, 2.25, 0, 0.75, 0.38, 0.42, s * -15);
            box(at, kimono, s * 1.3, 2.05, 0, 0.6, 0.65, 0.55, s * -15);
            box(at, dark, s * 1.62, 1.97, 0, 0.12, 0.7, 0.6, s * -15);
            box(at, skin, s * 1.8, 1.92, 0.05, 0.25, 0.25, 0.25, 0);
        }
        // kula w prawej rece bossa
        box(at, glow, -1.9, 2.4, 0.2, 0.5, 0.5, 0.5, 45);
        box(at, Material.PINK_STAINED_GLASS, -1.9, 2.4, 0.2, 0.7, 0.7, 0.7, 0);
        // glowa i oczy
        box(at, skin, 0, 2.98, 0, 0.75, 0.75, 0.7, 0);
        box(at, glow, -0.18, 2.95, 0.36, 0.17, 0.12, 0.04, 0);
        box(at, glow, 0.18, 2.95, 0.36, 0.17, 0.12, 0.04, 0);
        // wlosy
        box(at, hair, 0, 3.38, 0, 0.9, 0.22, 0.85, 0);
        box(at, hair, 0, 2.55, -0.42, 0.95, 1.75, 0.22, 0);
        box(at, hair, -0.45, 2.75, 0, 0.18, 1.25, 0.65, -6);
        box(at, hair, 0.45, 2.75, 0, 0.18, 1.25, 0.65, 6);
        box(at, hair, -0.2, 3.25, 0.37, 0.35, 0.22, 0.08, 15);
        box(at, hair, 0.22, 3.25, 0.37, 0.35, 0.22, 0.08, -15);
        // poroze z kwiatami
        for (int s = -1; s <= 1; s += 2) {
            box(at, wood, s * 0.35, 3.75, 0, 0.12, 0.65, 0.12, s * -30);
            box(at, wood, s * 0.65, 4.12, 0, 0.1, 0.55, 0.1, s * -55);
            box(at, wood, s * 0.45, 4.15, 0, 0.09, 0.4, 0.09, s * 10);
            box(at, leaves, s * 0.9, 4.3, 0, 0.3, 0.3, 0.3, 45);
            box(at, leaves, s * 0.42, 4.4, 0, 0.22, 0.22, 0.22, 30);
        }
    }

    private void box(Location at, Material m, double x, double y, double z,
                     double w, double h, double d, double rollDeg) {
        parts.add(at.getWorld().spawn(at, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setTeleportDuration(3);
            Quaternionf rot = new Quaternionf().rotateZ((float) Math.toRadians(rollDeg));
            Vector3f half = new Vector3f((float) w / 2, (float) h / 2, (float) d / 2).rotate(rot);
            Vector3f pos = new Vector3f((float) x, (float) y, (float) z).sub(half);
            b.setTransformation(new Transformation(pos, rot,
                    new Vector3f((float) w, (float) h, (float) d), new Quaternionf()));
            if (m == Material.PEARLESCENT_FROGLIGHT) b.setBrightness(new Display.Brightness(15, 15));
        }));
    }

    void move(Location to) {
        Location l = to.clone();
        l.setPitch(0);
        parts.forEach(p -> p.teleport(l));
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
