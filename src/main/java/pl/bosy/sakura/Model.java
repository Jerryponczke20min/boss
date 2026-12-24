package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Animowany model 3D z BlockDisplay. Przod to +Z, (0,0,0) to stopy. */
class Model {
    private enum G { BODY, HEAD, HAIR, ARM_L, ARM_R, LEG_L, LEG_R, SKIRT, ORB, PETAL }
    private record Part(BlockDisplay e, G g, Vector3f c, Vector3f size, Quaternionf rot) {}
    private final List<Part> parts = new ArrayList<>();
    private final Location at;

    Model(Location at) {
        this.at = at;
        Material kimono = Material.PINK_CONCRETE, dark = Material.PURPLE_TERRACOTTA,
                light = Material.CHERRY_PLANKS, skin = Material.WHITE_TERRACOTTA,
                hair = Material.PINK_WOOL, leaves = Material.CHERRY_LEAVES,
                wood = Material.STRIPPED_CHERRY_LOG, glow = Material.PEARLESCENT_FROGLIGHT;
        box(G.LEG_L, dark, -0.25, 0.45, 0, 0.3, 0.9, 0.3, 0);
        box(G.LEG_R, dark, 0.25, 0.45, 0, 0.3, 0.9, 0.3, 0);
        box(G.SKIRT, kimono, 0, 0.85, 0, 1.7, 0.35, 1.0, 0);
        box(G.SKIRT, kimono, 0, 1.2, 0, 1.4, 0.4, 0.85, 0);
        box(G.SKIRT, dark, 0, 1.55, 0, 1.1, 0.35, 0.7, 0);
        box(G.SKIRT, light, 0, 1.05, 0.48, 0.45, 0.9, 0.1, 0);
        box(G.SKIRT, leaves, -0.95, 0.75, -0.1, 0.45, 0.25, 0.9, 25);
        box(G.SKIRT, leaves, 0.95, 0.75, -0.1, 0.45, 0.25, 0.9, -25);
        box(G.BODY, kimono, 0, 2.15, 0, 0.9, 0.85, 0.5, 0);
        box(G.BODY, Material.CRYING_OBSIDIAN, 0, 1.78, 0, 1.0, 0.25, 0.6, 0);
        box(G.BODY, glow, 0, 1.78, 0.32, 0.25, 0.25, 0.08, 45);
        box(G.BODY, light, -0.15, 2.3, 0.27, 0.18, 0.65, 0.06, -20);
        box(G.BODY, light, 0.15, 2.3, 0.27, 0.18, 0.65, 0.06, 20);
        for (int s = -1; s <= 1; s += 2) {
            G arm = s < 0 ? G.ARM_L : G.ARM_R;
            box(arm, light, s * 0.75, 2.25, 0, 0.75, 0.38, 0.42, s * -15);
            box(arm, kimono, s * 1.3, 2.05, 0, 0.6, 0.65, 0.55, s * -15);
            box(arm, dark, s * 1.62, 1.97, 0, 0.12, 0.7, 0.6, s * -15);
            box(arm, skin, s * 1.8, 1.92, 0.05, 0.25, 0.25, 0.25, 0);
        }
        box(G.ORB, glow, -1.9, 2.4, 0.2, 0.5, 0.5, 0.5, 45);
        box(G.ORB, Material.PINK_STAINED_GLASS, -1.9, 2.4, 0.2, 0.7, 0.7, 0.7, 0);
        box(G.HEAD, skin, 0, 2.98, 0, 0.75, 0.75, 0.7, 0);
        box(G.HEAD, glow, -0.18, 2.95, 0.36, 0.17, 0.12, 0.04, 0);
        box(G.HEAD, glow, 0.18, 2.95, 0.36, 0.17, 0.12, 0.04, 0);
        box(G.HEAD, hair, 0, 3.38, 0, 0.9, 0.22, 0.85, 0);
        box(G.HAIR, hair, 0, 2.55, -0.42, 0.95, 1.75, 0.22, 0);
        box(G.HEAD, hair, -0.45, 2.75, 0, 0.18, 1.25, 0.65, -6);
        box(G.HEAD, hair, 0.45, 2.75, 0, 0.18, 1.25, 0.65, 6);
        box(G.HEAD, hair, -0.2, 3.25, 0.37, 0.35, 0.22, 0.08, 15);
        box(G.HEAD, hair, 0.22, 3.25, 0.37, 0.35, 0.22, 0.08, -15);
        for (int s = -1; s <= 1; s += 2) {
            box(G.HEAD, wood, s * 0.35, 3.75, 0, 0.12, 0.65, 0.12, s * -30);
            box(G.HEAD, wood, s * 0.65, 4.12, 0, 0.1, 0.55, 0.1, s * -55);
            box(G.HEAD, wood, s * 0.45, 4.15, 0, 0.09, 0.4, 0.09, s * 10);
            box(G.HEAD, leaves, s * 0.9, 4.3, 0, 0.3, 0.3, 0.3, 45);
            box(G.HEAD, leaves, s * 0.42, 4.4, 0, 0.22, 0.22, 0.22, 30);
        }
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            box(G.PETAL, i % 2 == 0 ? glow : leaves, Math.cos(a) * 2.4, 1.2 + (i % 3) * 0.6,
                    Math.sin(a) * 2.4, 0.22, 0.22, 0.22, 45);
        }
    }

    private void box(G g, Material m, double x, double y, double z, double w, double h, double d, double roll) {
        Vector3f c = new Vector3f((float) x, (float) y, (float) z);
        Vector3f size = new Vector3f((float) w, (float) h, (float) d);
        Quaternionf rot = new Quaternionf().rotateZ((float) Math.toRadians(roll));
        BlockDisplay e = at.getWorld().spawn(at, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setTeleportDuration(3);
            b.setInterpolationDuration(3);
            if (m == Material.PEARLESCENT_FROGLIGHT) b.setBrightness(new Display.Brightness(15, 15));
        });
        Part part = new Part(e, g, c, size, rot);
        parts.add(part);
        apply(part, new Vector3f(), new Quaternionf(), 1);
    }

    private void apply(Part p, Vector3f pivot, Quaternionf q, float scale) {
        Vector3f center = new Vector3f(p.c).sub(pivot).rotate(q).add(pivot).mul(scale);
        Quaternionf rot = new Quaternionf(q).mul(p.rot);
        Vector3f size = new Vector3f(p.size).mul(scale);
        Vector3f corner = center.sub(new Vector3f(size).mul(0.5f).rotate(rot));
        p.e.setInterpolationDelay(0);
        p.e.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
    }

    /** t - ticki, walking - czy idzie, cast - rzuca umiejetnosc, strike - cios. */
    void animate(int t, boolean walking, boolean cast, boolean strike) {
        float breathe = (float) Math.sin(t / 8.0);
        float step = walking ? (float) Math.sin(t / 3.0) * 0.6f : 0;
        for (Part p : parts) {
            Vector3f pivot = new Vector3f();
            Quaternionf q = new Quaternionf();
            switch (p.g) {
                case ARM_L, ARM_R -> {
                    int s = p.g == G.ARM_L ? -1 : 1;
                    pivot.set(s * 0.45f, 2.35f, 0);
                    if (cast) q.rotateZ(s * (1.1f + (float) Math.sin(t / 2.0) * 0.15f));
                    else if (strike && s > 0) q.rotateY(-1.4f).rotateZ(0.3f);
                    else q.rotateZ(s * breathe * 0.15f).rotateX(step * s * 0.5f);
                }
                case LEG_L, LEG_R -> {
                    pivot.set(0, 0.9f, 0);
                    q.rotateX(p.g == G.LEG_L ? step : -step);
                }
                case SKIRT -> {
                    pivot.set(0, 1.7f, 0);
                    q.rotateZ((float) Math.sin(t / 10.0) * 0.05f).rotateX(walking ? 0.15f : breathe * 0.03f);
                }
                case HAIR -> {
                    pivot.set(0, 3.3f, -0.4f);
                    q.rotateX(cast ? 0.6f + breathe * 0.1f : 0.12f + breathe * 0.08f);
                }
                case HEAD -> {
                    pivot.set(0, 2.6f, 0);
                    q.rotateX(cast ? -0.25f : breathe * 0.04f).rotateY((float) Math.sin(t / 20.0) * 0.15f);
                }
                case ORB -> {
                    pivot.set(p.c);
                    q.rotateY(t / 5.0f).rotateX(t / 9.0f);
                }
                case PETAL -> q.rotateY(t / (cast ? 4.0f : 12.0f));
                default -> { }
            }
            Part moved = p;
            if (p.g == G.ORB) { // kula podaza za lewa reka
                Vector3f shoulder = new Vector3f(-0.45f, 2.35f, 0);
                Quaternionf arm = new Quaternionf().rotateZ(cast ? -1.1f : -breathe * 0.15f);
                Vector3f c = new Vector3f(p.c).sub(shoulder).rotate(arm).add(shoulder);
                moved = new Part(p.e, p.g, c, p.size, p.rot);
                pivot.set(c);
            }
            apply(moved, pivot, q, 1);
        }
    }

    /** Animacja smierci: obraca sie i kurczy (f od 0 do 1). */
    void die(float f) {
        Quaternionf q = new Quaternionf().rotateY(f * 12);
        parts.forEach(p -> apply(p, new Vector3f(), q, Math.max(0.05f, 1 - f)));
    }

    void move(Location to) {
        Location l = to.clone();
        l.setPitch(0);
        parts.forEach(p -> p.e.teleport(l));
    }

    void remove() { parts.forEach(p -> p.e.remove()); parts.clear(); }
}
