package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Wisniowy demon z BlockDisplay. Przod to +Z, (0,0,0) to stopy. */
class Model {
    private enum G { BODY, HEAD, JAW, HAIR, ARM_L, ARM_R, LEG, TAIL, WING_L, WING_R, SPEAR, CHAIN_L, CHAIN_R, PETAL }
    /** kc/kr/ks - polozenie nogi podczas kleczenia. */
    private record Part(BlockDisplay e, G g, Vector3f c, Vector3f size, Quaternionf rot,
                        Vector3f kc, Quaternionf kr, Vector3f ks) {}

    static final float S = 1.9f; // wielkosc bossa
    private static final Material DARK = Material.STRIPPED_CHERRY_LOG, SHADOW = Material.CHERRY_WOOD, WOOD = Material.STRIPPED_CHERRY_WOOD,
            PLANK = Material.CHERRY_PLANKS, LOG = Material.STRIPPED_CHERRY_LOG,
            LEAF = Material.CHERRY_LEAVES, GLOW = Material.PEARLESCENT_FROGLIGHT;

    float jerk; // sila szarpania na lancuchach
    float fight; // 0..1 - walczy, zeby sie wyrwac
    float throwAngle = Float.NaN; // zamach wlocznia
    float crawl; // 0..1 - czolga sie
    private final List<Part> parts = new ArrayList<>();
    private final Location at;
    private final Vector3f[] wrists = {new Vector3f(-1.8f, 1.5f, 0.42f).mul(S), new Vector3f(1.8f, 1.5f, 0.42f).mul(S)};

    Model(Location at) {
        this.at = at;
        // nogi (normalnie / na kolanach)
        for (int s = -1; s <= 1; s += 2) {
            leg(DARK, s * .35f, 1.5f, 0, s * .5f, .8f, .15f, s * .35f, .65f, 0, s * .5f, .15f, .7f, .42f);
            leg(WOOD, s * .5f, .8f, .15f, s * .55f, .08f, .05f, s * .5f, .15f, .7f, s * .55f, .12f, -.4f, .32f);
            for (int f = -1; f <= 1; f++)
                leg(LOG, s * .55f, .1f, .05f, s * .55f + f * .25f, .05f, .55f,
                        s * .55f, .12f, -.4f, s * .55f + f * .2f, .05f, -.85f, .12f);
        }
        // tulow, zebra, serce
        box(G.BODY, DARK, 0, 1.65, 0, .9, .45, .55);
        box(G.BODY, WOOD, 0, 2.05, 0, .75, .45, .48);
        box(G.BODY, PLANK, 0, 2.5, 0, 1.25, .65, .62);
        glow(G.BODY, GLOW, 0, 2.45, .33, .34, .4, .08);
        for (int i = 0; i < 3; i++)
            for (int s = -1; s <= 1; s += 2)
                limb(G.BODY, LOG, s * .6f, 2.72f - i * .25f, .22f, s * .12f, 2.56f - i * .25f, .4f, .09f);
        for (int s = -1; s <= 1; s += 2) {
            box(G.BODY, DARK, s * .72, 2.82, 0, .55, .38, .72);
            limb(G.BODY, LOG, s * .75f, 2.95f, 0, s * 1.15f, 3.55f, -.1f, .14f);
            limb(G.BODY, LOG, s * .6f, 2.95f, -.15f, s * .8f, 3.45f, -.35f, .1f);
            box(G.BODY, LEAF, s * .78, 3.02, .1, .4, .3, .4);
        }
        // strzepy kory wokol bioder
        for (int i = -2; i <= 2; i++) {
            limb(G.TAIL, i % 2 == 0 ? WOOD : DARK, i * .22f, 1.55f, .3f, i * .34f, .7f + Math.abs(i) * .12f, .45f, .2f);
            limb(G.TAIL, i % 2 == 0 ? DARK : PLANK, i * .24f, 1.6f, -.3f, i * .45f, .35f, -.8f, .24f);
        }
        // rece, szpony, kajdany
        for (int s = -1; s <= 1; s += 2) {
            G arm = s < 0 ? G.ARM_L : G.ARM_R;
            limb(arm, WOOD, s * .7f, 2.65f, 0, s * 1.35f, 2.05f, .1f, .42f);
            limb(arm, DARK, s * 1.35f, 2.05f, .1f, s * 1.8f, 1.45f, .4f, .3f);
            box(arm, PLANK, s * 1.82, 1.35, .45, .36, .32, .34);
            for (int f = -1; f <= 1 && s < 0; f++)
                limb(arm, LOG, s * 1.83f + f * .13f, 1.25f, .5f, s * 1.98f + f * .28f, .55f, .9f, .08f);
            for (int k = -1; k <= 1; k += 2) { // kajdan
                box(arm, PLANK, s * 1.76 + k * .24, 1.56, .38, .1, .22, .58);
                box(arm, Material.PINK_CONCRETE, s * 1.76, 1.56, .38 + k * .24, .58, .22, .1);
            }
            for (int i = 0; i < 5; i++) // zwisajacy kawalek lancucha
                add(s < 0 ? G.CHAIN_L : G.CHAIN_R, i % 2 == 0 ? Material.PINK_CONCRETE : PLANK,
                        new Vector3f(0, i, 0), new Vector3f(.16f, .28f, .07f), new Quaternionf(), true);
        }
        // wlocznia w zacisnietej dloni
        limb(G.SPEAR, LOG, 1.82f, .1f, .45f, 1.82f, 4.5f, .45f, .14f);
        glow(G.SPEAR, GLOW, 1.82, 5.0, .45, .18, .95, .1);
        limb(G.SPEAR, PLANK, 1.82f, 4.45f, .45f, 1.42f, 5.15f, .45f, .12f);
        limb(G.SPEAR, PLANK, 1.82f, 4.45f, .45f, 2.22f, 5.15f, .45f, .12f);
        box(G.SPEAR, LEAF, 1.62, 4.45, .45, .34, .34, .34);
        box(G.SPEAR, LEAF, 2.02, 4.4, .45, .3, .3, .3);
        for (int f = -1; f <= 1; f++) { // palce owiniete wokol drzewca
            box(G.SPEAR, PLANK, 1.82, 1.35 + f * .11, .6, .34, .09, .1);
            box(G.SPEAR, PLANK, 1.96, 1.35 + f * .11, .47, .1, .09, .3);
        }
        // glowa
        box(G.HEAD, PLANK, 0, 3.32, .02, .86, .7, .74);
        box(G.HEAD, SHADOW, -.21, 3.37, .39, .3, .22, .06);
        box(G.HEAD, SHADOW, .21, 3.37, .39, .3, .22, .06);
        glow(G.HEAD, GLOW, -.21, 3.36, .43, .17, .09, .04);
        glow(G.HEAD, GLOW, .21, 3.36, .43, .17, .09, .04);
        box(G.HEAD, SHADOW, 0, 3.03, .38, .64, .2, .06);
        box(G.JAW, WOOD, 0, 2.82, .08, .7, .17, .68);
        for (int i = -2; i <= 2; i++) {
            float x = i * .13f;
            limb(G.HEAD, LOG, x, 3.12f, .43f, x, i % 2 == 0 ? 2.92f : 2.99f, .44f, .07f);
            limb(G.JAW, LOG, x + .06f, 2.88f, .43f, x + .06f, 3.04f, .44f, .06f);
        }
        // korona z galezi
        box(G.HEAD, DARK, 0, 3.72, -.03, .98, .18, .88);
        for (int s = -1; s <= 1; s += 2) {
            limb(G.HEAD, DARK, s * .3f, 3.68f, 0, s * .9f, 4.35f, -.1f, .24f);
            limb(G.HEAD, DARK, s * .9f, 4.35f, -.1f, s * 1.65f, 4.6f, .1f, .18f);
            limb(G.HEAD, WOOD, s * 1.65f, 4.6f, .1f, s * 1.95f, 5.3f, .3f, .12f);
            limb(G.HEAD, WOOD, s * .9f, 4.35f, -.1f, s * .7f, 5.2f, -.25f, .14f);
            limb(G.HEAD, WOOD, s * 1.4f, 4.52f, .03f, s * 1.3f, 5.1f, 0, .1f);
            box(G.HEAD, LEAF, s * 1.95, 5.35, .3, .5, .45, .5);
            box(G.HEAD, LEAF, s * .7, 5.25, -.25, .42, .4, .42);
            box(G.HEAD, LEAF, s * 1.3, 5.15, 0, .32, .32, .32);
        }
        for (int i = -3; i <= 3; i++)
            limb(G.HAIR, i % 2 == 0 ? WOOD : PLANK, i * .14f, 3.68f, -.4f, i * .32f, 1.8f + Math.abs(i) * .2f, -.8f, .16f);
        // skrzydla z galezi
        for (int s = -1; s <= 1; s += 2) {
            G w = s < 0 ? G.WING_L : G.WING_R;
            for (int i = 0; i < 3; i++) {
                float mx = s * (1.7f + i * .15f), my = 3.9f - i * .65f;
                float ex = s * (3.1f - i * .2f), ey = 3.5f - i * 1.0f;
                limb(w, DARK, s * .3f, 2.6f, -.35f, mx, my, -.85f, .2f);
                limb(w, WOOD, mx, my, -.85f, ex, ey, -.6f, .12f);
                box(w, LEAF, ex, ey, -.6, .55, .5, .55);
                box(w, LEAF, mx, my, -.85, .36, .34, .36);
            }
        }
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * 2 * i / 10;
            box(G.PETAL, i % 2 == 0 ? GLOW : LEAF, Math.cos(a) * 2.8, .7 + (i % 4) * .7, Math.sin(a) * 2.8, .24, .24, .24);
        }
        animate(0, 0, false, false, false, -1);
    }

    private Part add(G g, Material m, Vector3f c, Vector3f size, Quaternionf rot, boolean bright) {
        return add(g, m, c, size, rot, bright, null, null, null);
    }

    private Part add(G g, Material m, Vector3f c, Vector3f size, Quaternionf rot, boolean bright,
                     Vector3f kc, Quaternionf kr, Vector3f ks) {
        BlockDisplay e = at.getWorld().spawn(at, BlockDisplay.class, b -> {
            b.setBlock(m.createBlockData());
            b.setPersistent(false);
            b.setTeleportDuration(3);
            b.setInterpolationDuration(3);
            b.setViewRange(3);
            if (bright) b.setBrightness(new Display.Brightness(15, 15));
            if (m == GLOW) {
                b.setGlowing(true);
                b.setGlowColorOverride(Color.fromRGB(255, 60, 190));
            }
        });
        Part part = new Part(e, g, c, size, rot, kc, kr, ks);
        parts.add(part);
        return part;
    }

    private void box(G g, Material m, double x, double y, double z, double w, double h, double d) {
        add(g, m, new Vector3f((float) x, (float) y, (float) z),
                new Vector3f((float) w, (float) h, (float) d), new Quaternionf(), false);
    }

    private void glow(G g, Material m, double x, double y, double z, double w, double h, double d) {
        add(g, m, new Vector3f((float) x, (float) y, (float) z),
                new Vector3f((float) w, (float) h, (float) d), new Quaternionf(), true);
    }

    private static Quaternionf along(Vector3f dir) {
        return new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(dir).normalize());
    }

    private void limb(G g, Material m, float ax, float ay, float az, float bx, float by, float bz, float thick) {
        Vector3f dir = new Vector3f(bx - ax, by - ay, bz - az);
        add(g, m, new Vector3f((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2),
                new Vector3f(thick, dir.length(), thick), along(dir), false);
    }

    private void leg(Material m, float ax, float ay, float az, float bx, float by, float bz,
                     float cx, float cy, float cz, float dx, float dy, float dz, float thick) {
        Vector3f d1 = new Vector3f(bx - ax, by - ay, bz - az), d2 = new Vector3f(dx - cx, dy - cy, dz - cz);
        add(G.LEG, m, new Vector3f((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2),
                new Vector3f(thick, d1.length(), thick), along(d1), false,
                new Vector3f((cx + dx) / 2, (cy + dy) / 2, (cz + dz) / 2), along(d2),
                new Vector3f(thick, d2.length(), thick));
    }

    private void set(Part p, Vector3f center, Quaternionf rot, Vector3f size) {
        Vector3f sz = new Vector3f(size).mul(S);
        Vector3f corner = new Vector3f(center).mul(S).sub(new Vector3f(sz).mul(.5f).rotate(rot));
        p.e.setInterpolationDelay(0);
        p.e.setTransformation(new Transformation(corner, rot, sz, new Quaternionf()));
    }

    private static Vector3f around(Vector3f point, Vector3f pivot, Quaternionf q) {
        return new Vector3f(point).sub(pivot).rotate(q).add(pivot);
    }

    /**
     * kneel 0..1 - kleczenie, struggle 0..1 - szarpie lancuchy (-1 = nie).
     */
    void animate(int t, float kneel, boolean walking, boolean cast, boolean strike, float struggle) {
        float breathe = (float) Math.sin(t / 8.0);
        Vector3f hip = new Vector3f(0, 1.5f, 0);
        Quaternionf lean = new Quaternionf().rotateX(.3f * kneel + .75f * crawl);
        float drop = -.85f * kneel;
        Quaternionf[] arms = new Quaternionf[2];
        Vector3f[] wristNow = new Vector3f[2];
        for (int i = 0; i < 2; i++) {
            int s = i == 0 ? -1 : 1;
            Quaternionf q = new Quaternionf();
            if (struggle >= 0) q.rotateZ(s * (-.3f + struggle * 1.5f + (float) Math.sin(t * 1.3 + i) * .18f));
            else if (cast) q.rotateZ(s * (1.5f + (float) Math.sin(t / 1.5) * .2f));
            else if (strike && s > 0) q.rotateY(-1.5f).rotateX(-.9f);
            else q.rotateZ(s * breathe * .15f).rotateX(walking ? (float) Math.sin(t / 5.0) * s * .45f : 0);
            q.slerp(new Quaternionf().rotateZ(s * 1.85f), kneel);
            q.rotateZ(-s * jerk * .25f);
            q.rotateZ(fight * (float) Math.sin(t * .45 + i * 3.14) * .6f)
                    .rotateX(fight * (float) Math.sin(t * .35 + i * 2) * .5f);
            if (i == 1 && !Float.isNaN(throwAngle)) q = new Quaternionf().rotateX(throwAngle).rotateZ(1.9f);
            if (crawl > 0) { // rece na zmiane siegaja do przodu i ciagna
                float reach = (float) Math.sin(t * .25 + i * 3.14);
                q = new Quaternionf().rotateY(-s * (1.25f + reach * .35f)).rotateZ(-s * (.45f - Math.max(0, reach) * .5f));
            }
            arms[i] = q;
            Vector3f w = around(new Vector3f(s * 1.8f, 1.5f, .42f), new Vector3f(s * .7f, 2.65f, 0), q);
            wristNow[i] = around(w, hip, lean).add(0, drop, 0);
            wrists[i] = new Vector3f(wristNow[i]).mul(S);
        }
        for (Part p : parts) {
            if (p.g == G.LEG) {
                Vector3f c = new Vector3f(p.c).lerp(p.kc, kneel);
                Quaternionf r = new Quaternionf(p.rot).slerp(p.kr, kneel);
                if (fight > 0) { // wierzga nogami
                    Quaternionf kick = new Quaternionf()
                            .rotateX(fight * (float) Math.sin(t * .5 + (p.c.x > 0 ? 3.14 : 0)) * .7f);
                    c = around(c, hip, kick);
                    r = new Quaternionf(kick).mul(r);
                }
                if (walking) {
                    Quaternionf step = new Quaternionf().rotateX((float) Math.sin(t / 5.0) * .5f * Math.signum(p.c.x));
                    c = around(c, hip, step);
                    r = new Quaternionf(step).mul(r);
                    c.y += Math.max(0, (float) Math.cos(t / 5.0) * -Math.signum(p.c.x)) * .28f; // unosi stope
                }
                set(p, c, r, new Vector3f(p.size).lerp(p.ks, kneel));
                continue;
            }
            if (p.g == G.CHAIN_L || p.g == G.CHAIN_R) {
                int i = (int) p.c.y;
                Vector3f c = new Vector3f(wristNow[p.g == G.CHAIN_L ? 0 : 1])
                        .add((float) Math.sin(t / 7.0 + i * .6) * .035f * i, -.2f - .22f * i, 0);
                set(p, c, new Quaternionf().rotateY((i % 2) * 1.57f), p.size);
                continue;
            }
            if (p.g == G.SPEAR) { // chwyt zawsze w srodku dloni
                Vector3f rest = new Vector3f(1.82f, 1.35f, .45f);
                Vector3f palm = around(rest, new Vector3f(.7f, 2.65f, 0), arms[1]);
                palm = around(palm, hip, lean).add(0, drop, 0);
                Quaternionf q = new Quaternionf().rotateX(!Float.isNaN(throwAngle) || crawl > 0 ? 1.35f
                        : strike ? 1.0f : cast ? .25f : .06f);
                set(p, around(p.c, rest, q).add(palm.sub(rest)), new Quaternionf(q).mul(p.rot), p.size);
                continue;
            }
            Vector3f pivot = new Vector3f();
            Quaternionf q = new Quaternionf();
            switch (p.g) {
                case ARM_L, ARM_R -> {
                    int i = p.g == G.ARM_L ? 0 : 1;
                    pivot.set(i == 0 ? -.7f : .7f, 2.65f, 0);
                    q.set(arms[i]);
                }
                case WING_L, WING_R -> {
                    int s = p.g == G.WING_L ? -1 : 1;
                    pivot.set(s * .3f, 2.6f, -.35f);
                    float flap = (float) Math.sin(t / (cast || struggle >= 0 ? 2.5 : 7.0));
                    q.rotateY(s * flap * .35f).rotateZ(-s * .6f * kneel);
                }
                case TAIL -> {
                    pivot.set(hip);
                    q.rotateY((float) Math.sin(t / 9.0) * .15f).rotateX(walking ? .18f : breathe * .04f);
                }
                case HAIR -> {
                    pivot.set(0, 3.68f, -.2f);
                    q.rotateX(cast ? .55f : .1f + breathe * .09f);
                }
                case HEAD, JAW -> {
                    pivot.set(0, 2.9f, 0);
                    if (struggle >= 0) q.rotateY((float) Math.sin(t / 3.0) * .45f).rotateX(-.3f);
                    else q.rotateY((float) Math.sin(t / 18.0) * .2f * (1 - kneel))
                            .rotateX(cast ? -.35f : breathe * .05f + .55f * kneel);
                    q.rotateX(-jerk * .45f);
                    q.rotateY(fight * (float) Math.sin(t * .4) * .7f);
                    if (p.g == G.JAW) q.rotateX(fight * .5f + jerk * .5f + (cast || strike || struggle >= 0 ? .55f : .08f + Math.abs(breathe) * .08f));
                }
                case PETAL -> q.rotateY(t / (cast ? 4.0f : 12.0f));
                default -> { }
            }
            Vector3f c = around(p.c, pivot, q);
            Quaternionf r = new Quaternionf(q).mul(p.rot);
            if (p.g != G.PETAL) {
                c = around(c, hip, lean).add(0, drop, 0);
                r = new Quaternionf(lean).mul(r);
            }
            set(p, c, r, p.size);
        }
    }

    private static Location toWorld(Location base, Vector3f local) {
        Vector3f v = new Vector3f(local).rotateY((float) Math.toRadians(-base.getYaw()));
        return base.clone().add(v.x, v.y, v.z);
    }

    /** Nadgarstek w swiecie: 0 = lewy, 1 = prawy. */
    Location wrist(Location base, int side) { return toWorld(base, wrists[side]); }

    /** Miejsce chwytu wloczni w prawej dloni. */
    Location grip(Location base) { return wrist(base, 1); }

    /** Usuwa wlocznie z modelu (zostala wyrzucona). */
    void dropSpear() {
        parts.removeIf(p -> {
            if (p.g != G.SPEAR) return false;
            p.e.remove();
            return true;
        });
    }

    void move(Location to) {
        Location l = to.clone();
        l.setPitch(0);
        parts.forEach(p -> p.e.teleport(l));
    }

    void remove() { parts.forEach(p -> p.e.remove()); parts.clear(); }
}
