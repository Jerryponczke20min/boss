package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Ludzka dlon z wisni: dlon, 4 palce, kciuk, przedramie. Wnetrze dloni patrzy w +Z, (0,0,0) to nadgarstek. */
class Hand {
    private static final Material SKIN = Material.STRIPPED_CHERRY_WOOD, CREASE = Material.STRIPPED_CHERRY_LOG,
            NAIL = Material.PINK_CONCRETE;
    private final List<BlockDisplay> parts = new ArrayList<>();
    private final Location origin;
    private int next;
    private final Quaternionf turn = new Quaternionf(), lean = new Quaternionf();
    private static final Vector3f PIVOT = new Vector3f(0, -9, 0); // ramie wychyla sie od ziemi

    Hand(Location at) { origin = at; }

    /** curl 0 = otwarta, 1 = zacisnieta; wiggle = ruch palcow. */
    void update(Location base, float yaw, float curl, float wiggle, float tilt) {
        next = 0;
        turn.identity().rotateY(yaw);
        lean.identity().rotateX(tilt);
        Location at = base.clone();
        at.setYaw(0);
        at.setPitch(0);
        // przedramie, nadgarstek, dlon
        seg(v(0, -12, -.3f), v(0, -1, 0), 3.4f, 2.4f, CREASE);
        seg(v(0, -1.4f, 0), v(0, .8f, 0), 3.9f, 2.0f, SKIN);
        seg(v(0, .4f, 0), v(0, 5.2f, 0), 6.4f, 1.6f, SKIN);
        seg(v(-1.9f, .8f, .55f), v(-1.2f, 3.4f, .55f), 2.0f, .9f, CREASE); // poduszki dloni
        seg(v(1.9f, .8f, .55f), v(1.4f, 3.6f, .55f), 2.2f, 1.0f, CREASE);
        float[] length = {2.3f, 2.8f, 3.0f, 2.6f};
        for (int f = 0; f < 4; f++) {
            float x = -2.45f + f * 1.63f;
            float c = Math.max(0, curl + wiggle * (float) Math.sin(f * 1.7));
            finger(v(x, 5.0f, 0), new float[]{length[f], length[f] * .8f, length[f] * .65f},
                    c, new Vector3f(x * .06f, 1, 0), 1.45f);
        }
        finger(v(2.8f, 1.6f, .2f), new float[]{2.5f, 2.0f, 1.6f}, curl * .8f,
                new Vector3f(.8f - curl * 1.1f, .7f, .25f), 1.6f);
        parts.forEach(d -> d.teleport(at));
    }

    /** Trzy czlony zginajace sie w strone +Z, z paznokciem. */
    private void finger(Vector3f start, float[] len, float curl, Vector3f up, float width) {
        Vector3f from = new Vector3f(start), dir = new Vector3f(up).normalize();
        float angle = 0;
        for (int i = 0; i < 3; i++) {
            angle += curl * (i == 0 ? .75f : .85f);
            Vector3f d = new Vector3f(dir).mul((float) Math.cos(angle)).add(0, 0, (float) Math.sin(angle)).normalize();
            Vector3f to = new Vector3f(d).mul(len[i]).add(from);
            float w = width * (1 - i * .14f);
            seg(from, to, w, w * .9f, SKIN);
            seg(v(to.x, to.y, to.z).sub(new Vector3f(d).mul(.18f)), v(to.x, to.y, to.z).add(new Vector3f(d).mul(.18f)),
                    w * 1.08f, w, CREASE); // staw
            if (i == 2) {
                Vector3f back = new Vector3f(0, (float) Math.sin(angle), -(float) Math.cos(angle)).mul(w * .45f);
                seg(new Vector3f(from).lerp(to, .45f).add(back), new Vector3f(to).add(new Vector3f(d).mul(.45f)).add(back),
                        w * .6f, .3f, NAIL);
            }
            from = to;
        }
    }

    private static Vector3f v(float x, float y, float z) { return new Vector3f(x, y, z); }

    private void seg(Vector3f a, Vector3f b, float width, float depth, Material m) {
        Vector3f dir = new Vector3f(b).sub(a);
        Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(dir).normalize());
        Vector3f size = new Vector3f(width, dir.length(), depth);
        Vector3f center = new Vector3f(a).add(b).mul(.5f).sub(PIVOT).rotate(lean).add(PIVOT).rotate(turn);
        rot = new Quaternionf(turn).mul(lean).mul(rot);
        Vector3f corner = center.sub(new Vector3f(size).mul(.5f).rotate(rot));
        if (next == parts.size())
            parts.add(origin.getWorld().spawn(origin, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setPersistent(false);
                d.setTeleportDuration(3);
                d.setInterpolationDuration(3);
                d.setViewRange(4);
            }));
        BlockDisplay d = parts.get(next++);
        d.setInterpolationDelay(0);
        d.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
