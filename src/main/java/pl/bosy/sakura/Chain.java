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

/** Rozowy lancuch miedzy dwoma punktami. */
class Chain {
    final List<BlockDisplay> links = new ArrayList<>();

    Chain(Location a, Location b) {
        int n = Math.max(4, Math.min(80, (int) (a.distance(b) / 0.55)));
        for (int i = 0; i < n; i++) {
            Material m = i % 2 == 0 ? Material.PINK_CONCRETE : Material.CHERRY_PLANKS;
            links.add(a.getWorld().spawn(a, BlockDisplay.class, d -> {
                d.setBlock(m.createBlockData());
                d.setPersistent(false);
                d.setTeleportDuration(2);
                d.setViewRange(3);
                d.setBrightness(new Display.Brightness(14, 14));
            }));
        }
        set(a, a);
    }

    void set(Location a, Location b) {
        Vector dir = b.toVector().subtract(a.toVector());
        Vector3f up = dir.lengthSquared() < 0.001 ? new Vector3f(0, 1, 0)
                : new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()).normalize();
        for (int i = 0; i < links.size(); i++) {
            Location l = a.clone().add(dir.clone().multiply((i + 0.5) / links.size()));
            l.setYaw(0);
            l.setPitch(0);
            Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), up).rotateY((i % 2) * 1.57f);
            Vector3f size = new Vector3f(0.38f, 0.68f, 0.13f);
            Vector3f corner = new Vector3f(size).mul(-0.5f).rotate(rot);
            links.get(i).setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
            links.get(i).teleport(l);
        }
    }

    void remove() { links.forEach(BlockDisplay::remove); links.clear(); }
}
