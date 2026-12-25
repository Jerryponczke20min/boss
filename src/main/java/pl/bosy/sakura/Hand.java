package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Wielka reka z wisniowego drewna wychodzaca z ziemi. */
class Hand {
    private final List<BlockDisplay> parts = new ArrayList<>();
    private int next;

    Hand(Location at) {
        for (int i = 0; i < 17; i++) {
            Material m = i == 15 ? Material.CHERRY_PLANKS
                    : i % 3 == 2 ? Material.STRIPPED_CHERRY_LOG : Material.STRIPPED_CHERRY_WOOD;
            parts.add(at.getWorld().spawn(at, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setPersistent(false);
                d.setTeleportDuration(3);
                d.setInterpolationDuration(3);
                d.setViewRange(3);
            }));
        }
    }

    /** curl 0 = otwarta, 1 = zacisnieta. */
    void update(Location base, float curl) {
        next = 0;
        for (int f = 0; f < 5; f++) {
            double a = Math.PI * 2 * f / 5;
            float x = (float) Math.cos(a) * 4.8f, z = (float) Math.sin(a) * 4.8f;
            Vector3f p0 = new Vector3f(x * .75f, .3f, z * .75f);
            Vector3f p1 = new Vector3f(x * (1.15f - .1f * curl), 4f, z * (1.15f - .1f * curl));
            Vector3f p2 = new Vector3f(x * (1.15f - .55f * curl), 7.2f, z * (1.15f - .55f * curl));
            Vector3f p3 = new Vector3f(x * (1.1f - .95f * curl), 10f - 1.8f * curl, z * (1.1f - .95f * curl));
            segment(p0, p1, 1.4f);
            segment(p1, p2, 1.1f);
            segment(p2, p3, .65f);
        }
        segment(new Vector3f(0, -.8f, 0), new Vector3f(0, .7f, 0), 6.5f);  // dlon
        segment(new Vector3f(0, -9f, 0), new Vector3f(0, -.8f, 0), 3.2f);  // przedramie
        parts.forEach(d -> d.teleport(base));
    }

    private void segment(Vector3f a, Vector3f b, float thick) {
        Vector3f dir = new Vector3f(b).sub(a);
        Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(dir).normalize());
        Vector3f size = new Vector3f(thick, dir.length(), thick);
        Vector3f corner = new Vector3f(a).add(b).mul(.5f).sub(new Vector3f(size).mul(.5f).rotate(rot));
        BlockDisplay d = parts.get(next++);
        d.setInterpolationDelay(0);
        d.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
