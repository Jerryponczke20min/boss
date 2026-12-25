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

/** Gruby swiecacy lancuch. Ogniwa zawsze na siebie zachodza, bez wzgledu na dlugosc. */
class Chain {
    final List<BlockDisplay> links = new ArrayList<>(); // po 4 elementy na ogniwo

    /** a, b - pelna dlugosc lancucha (od niej zalezy liczba ogniw). */
    Chain(Location a, Location b) {
        int n = Math.max(6, Math.min(60, (int) Math.ceil(a.distance(b) / 0.8)));
        for (int i = 0; i < n * 4; i++) {
            Material m = (i / 4) % 2 == 0 ? Material.PINK_CONCRETE : Material.PEARLESCENT_FROGLIGHT;
            links.add(a.getWorld().spawn(a, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setPersistent(false);
                d.setTeleportDuration(3);
                d.setInterpolationDuration(3);
                d.setViewRange(4);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setGlowing(true);
                d.setGlowColorOverride(Color.fromRGB(255, 40, 170));
            }));
        }
        set(a, a);
    }

    void set(Location a, Location b) {
        Vector dir = b.toVector().subtract(a.toVector());
        Vector3f up = dir.lengthSquared() < 0.001 ? new Vector3f(0, -1, 0)
                : new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()).normalize();
        int n = links.size() / 4;
        float h = Math.max(.6f, (float) (dir.length() / n) * 1.45f);
        for (int i = 0; i < n; i++) {
            Location l = a.clone().add(dir.clone().multiply((i + 0.5) / n));
            l.setYaw(0);
            l.setPitch(0);
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), up).rotateY((i % 2) * 1.57f);
            // {x, y, szerokosc, wysokosc}: dwa boki i dwie poprzeczki
            float[][] bars = {{-.3f, 0, .22f, h}, {.3f, 0, .22f, h},
                    {0, h / 2 - .11f, .6f, .22f}, {0, -h / 2 + .11f, .6f, .22f}};
            for (int k = 0; k < 4; k++) {
                float[] bar = bars[k];
                Vector3f size = new Vector3f(bar[2], bar[3], .22f);
                Vector3f corner = new Vector3f(bar[0] - bar[2] / 2, bar[1] - bar[3] / 2, -.11f).rotate(rot);
                BlockDisplay d = links.get(i * 4 + k);
                d.setInterpolationDelay(0);
                d.setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
                d.teleport(l);
            }
        }
    }

    void remove() { links.forEach(BlockDisplay::remove); links.clear(); }
}
