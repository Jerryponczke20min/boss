package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Gruby swiecacy lancuch miedzy dwoma punktami; ogniwo = ramka z 4 belek. */
class Chain {
    // {x, y, szerokosc, wysokosc}
    private static final float[][] BARS = {{-.32f, 0, .24f, 1.15f}, {.32f, 0, .24f, 1.15f},
            {0, .48f, .66f, .22f}, {0, -.48f, .66f, .22f}};
    final List<BlockDisplay> links = new ArrayList<>(); // po 4 elementy na ogniwo

    Chain(Location a, Location b) {
        int n = Math.max(4, Math.min(36, (int) (a.distance(b) / 0.85)));
        for (int i = 0; i < n * BARS.length; i++) {
            Material m = (i / BARS.length) % 2 == 0 ? Material.PINK_CONCRETE : Material.PEARLESCENT_FROGLIGHT;
            links.add(a.getWorld().spawn(a, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setPersistent(false);
                d.setTeleportDuration(3);
                d.setViewRange(4);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(Color.fromRGB(255, 40, 170));
            }));
        }
        set(a, b);
    }

    void set(Location a, Location b) {
        Vector dir = b.toVector().subtract(a.toVector());
        Vector3f up = dir.lengthSquared() < 0.001 ? new Vector3f(0, 1, 0)
                : new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()).normalize();
        int n = links.size() / BARS.length;
        for (int i = 0; i < n; i++) {
            Location l = a.clone().add(dir.clone().multiply((i + 0.5) / n));
            l.setYaw(0);
            l.setPitch(0);
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), up).rotateY((i % 2) * 1.57f);
            for (int k = 0; k < BARS.length; k++) {
                float[] bar = BARS[k];
                Vector3f size = new Vector3f(bar[2], bar[3], .24f);
                Vector3f corner = new Vector3f(bar[0] - bar[2] / 2, bar[1] - bar[3] / 2, -.12f).rotate(rot);
                BlockDisplay d = links.get(i * BARS.length + k);
                d.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
                d.teleport(l);
            }
        }
    }

    void remove() { links.forEach(BlockDisplay::remove); links.clear(); }
}
