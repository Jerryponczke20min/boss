package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Demoniczna Sakura z BlockDisplay. Przod to +Z, (0,0,0) to stopy. */
class Model {
    private enum G { BODY, HEAD, JAW, HAIR, ARM_L, ARM_R, TAIL, WING_L, WING_R, ORB, PETAL }
    private record Part(BlockDisplay e, G g, Vector3f c, Vector3f size, Quaternionf rot) {}
    private static final float S = 1.4f; // wielkosc bossa
    private final List<Part> parts = new ArrayList<>();
    private final Location at;

    Model(Location at) {
        this.at = at;
        Material black = Material.BLACK_CONCRETE, blood = Material.NETHER_WART_BLOCK,
                robe = Material.CRIMSON_HYPHAE, obs = Material.CRYING_OBSIDIAN,
                bone = Material.BONE_BLOCK, horn = Material.POLISHED_BLACKSTONE,
                leaves = Material.CHERRY_LEAVES, hair = Material.BLACK_WOOL,
                pink = Material.PINK_WOOL, red = Material.REDSTONE_BLOCK;

        // korzenie zamiast nog
        for (int i = 0; i < 7; i++) {
            double a = Math.PI * 2 * i / 7;
            float cx = (float) Math.cos(a), cz = (float) Math.sin(a);
            limb(G.TAIL, horn, cx * 0.3f, 1.2f, cz * 0.25f, cx * 0.75f, 0.55f, cz * 0.6f, 0.2f);
            limb(G.TAIL, blood, cx * 0.75f, 0.55f, cz * 0.6f, cx * 1.2f, 0.05f, cz * 1.0f, 0.11f);
        }
        // poszarpana szata
        box(G.BODY, robe, 0, 1.35, 0, 1.1, 0.5, 0.7);
        box(G.BODY, black, 0, 1.75, 0, 0.8, 0.4, 0.5);
        for (int i = -2; i <= 2; i++) {
            limb(G.TAIL, i % 2 == 0 ? blood : black, i * 0.24f, 1.25f, 0.37f, i * 0.38f, 0.35f + Math.abs(i) * 0.15f, 0.55f, 0.18f);
            limb(G.TAIL, i % 2 == 0 ? black : robe, i * 0.26f, 1.3f, -0.37f, i * 0.45f, 0.2f, -0.8f, 0.22f);
        }
        // klatka z zebrami i sercem
        box(G.BODY, black, 0, 2.35, 0, 1.15, 0.85, 0.55);
        glow(G.BODY, obs, 0, 2.4, 0.29, 0.34, 0.4, 0.08, Color.FUCHSIA);
        for (int i = 0; i < 3; i++)
            for (int s = -1; s <= 1; s += 2)
                limb(G.BODY, bone, s * 0.56f, 2.62f - i * 0.22f, 0.22f, s * 0.14f, 2.5f - i * 0.22f, 0.36f, 0.08f);
        // naramienniki z kolcami
        for (int s = -1; s <= 1; s += 2) {
            box(G.BODY, horn, s * 0.7, 2.75, 0, 0.45, 0.3, 0.65);
            limb(G.BODY, bone, s * 0.75f, 2.85f, 0, s * 1.1f, 3.4f, -0.1f, 0.12f);
        }
        // dlugie rece ze szponami
        for (int s = -1; s <= 1; s += 2) {
            G arm = s < 0 ? G.ARM_L : G.ARM_R;
            limb(arm, robe, s * 0.65f, 2.6f, 0, s * 1.35f, 2.05f, 0.1f, 0.36f);
            limb(arm, black, s * 1.35f, 2.05f, 0.1f, s * 1.8f, 1.45f, 0.4f, 0.24f);
            box(arm, horn, s * 1.82, 1.4, 0.43, 0.32, 0.28, 0.3);
            for (int f = -1; f <= 1; f++)
                limb(arm, bone, s * 1.83f + f * 0.12f, 1.32f, 0.48f, s * 1.95f + f * 0.25f, 0.7f, 0.85f, 0.07f);
        }
        // czaszka, oczodoly, czerwone oczy, zeby
        box(G.HEAD, bone, 0, 3.3, 0.02, 0.82, 0.68, 0.72);
        box(G.HEAD, black, -0.2, 3.35, 0.37, 0.28, 0.22, 0.06);
        box(G.HEAD, black, 0.2, 3.35, 0.37, 0.28, 0.22, 0.06);
        glow(G.HEAD, red, -0.2, 3.34, 0.41, 0.15, 0.09, 0.04, Color.RED);
        glow(G.HEAD, red, 0.2, 3.34, 0.41, 0.15, 0.09, 0.04, Color.RED);
        box(G.HEAD, black, 0, 3.02, 0.36, 0.62, 0.18, 0.06);
        box(G.JAW, bone, 0, 2.82, 0.08, 0.66, 0.16, 0.66);
        for (int i = -2; i <= 2; i++) {
            float x = i * 0.13f;
            limb(G.HEAD, bone, x, 3.1f, 0.41f, x, i % 2 == 0 ? 2.93f : 2.99f, 0.42f, 0.07f);
            limb(G.JAW, bone, x + 0.06f, 2.88f, 0.41f, x + 0.06f, 3.02f, 0.42f, 0.06f);
        }
        // wlosy
        box(G.HEAD, hair, 0, 3.69, -0.03, 0.96, 0.18, 0.86);
        for (int i = -3; i <= 3; i++) {
            limb(G.HAIR, i % 2 == 0 ? hair : pink, i * 0.14f, 3.65f, -0.38f, i * 0.3f, 1.7f + Math.abs(i) * 0.2f, -0.75f, 0.15f);
        }
        for (int s = -1; s <= 1; s += 2)
            limb(G.HAIR, hair, s * 0.45f, 3.65f, 0.1f, s * 0.6f, 2.5f, 0.15f, 0.16f);
        // wielkie poskrecane poroze
        for (int s = -1; s <= 1; s += 2) {
            limb(G.HEAD, horn, s * 0.3f, 3.65f, 0, s * 0.85f, 4.3f, -0.1f, 0.22f);
            limb(G.HEAD, horn, s * 0.85f, 4.3f, -0.1f, s * 1.6f, 4.55f, 0.1f, 0.17f);
            limb(G.HEAD, horn, s * 1.6f, 4.55f, 0.1f, s * 1.9f, 5.2f, 0.25f, 0.11f);
            limb(G.HEAD, horn, s * 0.85f, 4.3f, -0.1f, s * 0.7f, 5.1f, -0.2f, 0.13f);
            limb(G.HEAD, horn, s * 1.35f, 4.47f, 0.03f, s * 1.3f, 5.0f, 0, 0.09f);
            box(G.HEAD, leaves, s * 1.9, 5.25, 0.25, 0.34, 0.34, 0.34);
            box(G.HEAD, leaves, s * 0.7, 5.15, -0.2, 0.28, 0.28, 0.28);
        }
        // skrzydla z cierni
        for (int s = -1; s <= 1; s += 2) {
            G w = s < 0 ? G.WING_L : G.WING_R;
            for (int i = 0; i < 3; i++) {
                float mx = s * (1.6f + i * 0.15f), my = 3.7f - i * 0.65f;
                float ex = s * (2.9f - i * 0.2f), ey = 3.3f - i * 1.0f;
                limb(w, horn, s * 0.3f, 2.5f, -0.35f, mx, my, -0.8f, 0.18f);
                limb(w, horn, mx, my, -0.8f, ex, ey, -0.55f, 0.11f);
                box(w, leaves, ex, ey, -0.55, 0.42, 0.42, 0.42);
            }
        }
        // kula w lewej rece i krazace odlamki
        glow(G.ORB, Material.PEARLESCENT_FROGLIGHT, -1.9, 1.95, 0.6, 0.45, 0.45, 0.45, Color.FUCHSIA);
        box(G.ORB, Material.PURPLE_STAINED_GLASS, -1.9, 1.95, 0.6, 0.66, 0.66, 0.66);
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 * i / 10;
            box(G.PETAL, i % 2 == 0 ? obs : leaves, Math.cos(a) * 2.6, 0.7 + (i % 4) * 0.6,
                    Math.sin(a) * 2.6, 0.24, 0.24, 0.24);
        }
    }

    private Part add(G g, Material m, Vector3f c, Vector3f size, Quaternionf rot, Color glow) {
        BlockDisplay e = at.getWorld().spawn(at, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setTeleportDuration(3);
            b.setInterpolationDuration(3);
            if (glow != null) {
                b.setBrightness(new Display.Brightness(15, 15));
                b.setGlowing(true);
                b.setGlowColorOverride(glow);
            }
        });
        Part part = new Part(e, g, c, size, rot);
        parts.add(part);
        apply(part, new Vector3f(), new Quaternionf(), 1);
        return part;
    }

    private void box(G g, Material m, double x, double y, double z, double w, double h, double d) {
        add(g, m, new Vector3f((float) x, (float) y, (float) z),
                new Vector3f((float) w, (float) h, (float) d), new Quaternionf(), null);
    }

    private void glow(G g, Material m, double x, double y, double z, double w, double h, double d, Color color) {
        add(g, m, new Vector3f((float) x, (float) y, (float) z),
                new Vector3f((float) w, (float) h, (float) d), new Quaternionf(), color);
    }

    /** Belka od punktu a do punktu b. */
    private void limb(G g, Material m, float ax, float ay, float az, float bx, float by, float bz, float thick) {
        Vector3f dir = new Vector3f(bx - ax, by - ay, bz - az);
        float len = dir.length();
        add(g, m, new Vector3f((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2), new Vector3f(thick, len, thick),
                new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize()), null);
    }

    private void apply(Part p, Vector3f pivot, Quaternionf q, float scale) {
        Vector3f center = new Vector3f(p.c).sub(pivot).rotate(q).add(pivot).mul(S * scale);
        Quaternionf rot = new Quaternionf(q).mul(p.rot);
        Vector3f size = new Vector3f(p.size).mul(S * scale);
        Vector3f corner = center.sub(new Vector3f(size).mul(0.5f).rotate(rot));
        p.e.setInterpolationDelay(0);
        p.e.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
    }

    /** t - ticki, walking - czy idzie, cast - rzuca umiejetnosc, strike - cios. */
    void animate(int t, boolean walking, boolean cast, boolean strike) {
        float breathe = (float) Math.sin(t / 8.0);
        for (Part p : parts) {
            Vector3f pivot = new Vector3f();
            Quaternionf q = new Quaternionf();
            Part moved = p;
            switch (p.g) {
                case ARM_L, ARM_R -> {
                    int s = p.g == G.ARM_L ? -1 : 1;
                    pivot.set(s * 0.65f, 2.6f, 0);
                    if (cast) q.rotateZ(s * (1.5f + (float) Math.sin(t / 1.5) * 0.2f));
                    else if (strike && s > 0) q.rotateY(-1.5f).rotateX(-0.9f);
                    else q.rotateZ(s * breathe * 0.18f).rotateX(walking ? (float) Math.sin(t / 3.0) * s * 0.5f : 0);
                }
                case WING_L, WING_R -> {
                    int s = p.g == G.WING_L ? -1 : 1;
                    pivot.set(s * 0.3f, 2.5f, -0.35f);
                    float flap = (float) Math.sin(t / (cast ? 2.5 : 7.0));
                    q.rotateY(s * flap * 0.35f).rotateZ(s * (cast ? 0.25f : 0));
                }
                case TAIL -> {
                    pivot.set(0, 1.3f, 0);
                    q.rotateY((float) Math.sin(t / 9.0) * 0.18f).rotateX(walking ? 0.18f : breathe * 0.04f);
                }
                case HAIR -> {
                    pivot.set(0, 3.65f, -0.2f);
                    q.rotateX(cast ? 0.55f + breathe * 0.1f : 0.1f + breathe * 0.09f);
                }
                case HEAD, JAW -> {
                    pivot.set(0, 2.9f, 0);
                    q.rotateY((float) Math.sin(t / 18.0) * 0.2f).rotateX(cast ? -0.35f : breathe * 0.05f);
                    if (p.g == G.JAW) q.rotateX(cast || strike ? 0.5f : 0.08f + Math.abs(breathe) * 0.08f);
                }
                case ORB -> {
                    Vector3f shoulder = new Vector3f(-0.65f, 2.6f, 0);
                    Quaternionf arm = new Quaternionf().rotateZ(cast ? -1.5f : -breathe * 0.18f);
                    Vector3f c = new Vector3f(p.c).sub(shoulder).rotate(arm).add(shoulder);
                    moved = new Part(p.e, p.g, c, p.size, p.rot);
                    pivot.set(c);
                    q.rotateY(t / 5.0f).rotateX(t / 9.0f);
                }
                case PETAL -> q.rotateY(t / (cast ? 4.0f : 12.0f));
                default -> { }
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
