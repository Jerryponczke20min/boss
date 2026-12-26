package pl.bosy.sakura;

import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Wyrzucona wlocznia; (0,0,0) to miejsce chwytu, ostrze w strone kierunku. */
class Spear {
    private final List<BlockDisplay> parts = new ArrayList<>();
    private final List<float[]> shape = new ArrayList<>(); // x, y, szerokosc, dlugosc

    Spear(Location at) {
        add(at, Material.STRIPPED_CHERRY_LOG, 0, .9f, .14f, 4.4f);
        add(at, Material.PEARLESCENT_FROGLIGHT, 0, 3.6f, .18f, 1.0f);
        add(at, Material.CHERRY_PLANKS, -.22f, 3.4f, .12f, .8f);
        add(at, Material.CHERRY_PLANKS, .22f, 3.4f, .12f, .8f);
        add(at, Material.CHERRY_LEAVES, -.2f, 3.05f, .34f, .34f);
        add(at, Material.CHERRY_LEAVES, .2f, 3.0f, .3f, .3f);
    }

    private void add(Location at, Material m, float x, float y, float width, float length) {
        shape.add(new float[]{x, y, width, length});
        parts.add(at.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setInterpolationDuration(1);
            d.setViewRange(4);
            d.setBrightness(new Display.Brightness(15, 15));
        }));
    }

    void update(Location grip, Vector3f direction) {
        Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(direction).normalize());
        Location l = grip.clone();
        l.setYaw(0);
        l.setPitch(0);
        for (int i = 0; i < parts.size(); i++) {
            float[] s = shape.get(i);
            Vector3f size = new Vector3f(s[2], s[3], s[2]).mul(Model.S);
            Vector3f corner = new Vector3f(s[0], s[1], 0).mul(Model.S).rotate(rot)
                    .sub(new Vector3f(size).mul(.5f).rotate(rot));
            parts.get(i).setInterpolationDelay(0);
            parts.get(i).setTransformation(new Transformation(corner, rot, size, new Quaternionf()));
            parts.get(i).teleport(l);
        }
    }

    void remove() { parts.forEach(BlockDisplay::remove); parts.clear(); }
}
