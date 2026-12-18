package net.ucucraft.weather.fx;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Display entities for weather effects: never saved, tagged so leftovers from a crash are
 * removed when their chunk loads, and hidden from everyone except the players they are shown to.
 */
public final class Displays implements Listener {
    private final Plugin plugin;
    private final NamespacedKey tag;
    private final Set<Entity> live = new HashSet<>();

    public Displays(Plugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "fx");
    }

    /** An item display showing one of the pack's models, visible to nobody yet. */
    public ItemDisplay model(Location at, String model) {
        var item = new ItemStack(Material.PAPER);
        item.editMeta(m -> m.setItemModel(new NamespacedKey(PackBuilder.NS, model)));
        return at.getWorld().spawn(at, ItemDisplay.class, d -> {
            setup(d);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        });
    }

    /** Sets the colour that tinted pack models multiply their texture with (custom model data colour 0). */
    public static void tint(ItemDisplay d, org.bukkit.Color color) {
        var item = d.getItemStack();
        item.setData(io.papermc.paper.datacomponent.DataComponentTypes.CUSTOM_MODEL_DATA,
            io.papermc.paper.datacomponent.item.CustomModelData.customModelData().addColor(color).build());
        d.setItemStack(item);
    }

    /** A block display, visible to nobody yet (vanilla blocks need no pack). */
    public BlockDisplay block(Location at, BlockData block) {
        return at.getWorld().spawn(at, BlockDisplay.class, d -> {
            setup(d);
            d.setBlock(block);
        });
    }

    /** A translucent strip for clients using vanilla assets. */
    public Display veil(Location at, org.bukkit.Color color) {
        return at.getWorld().spawn(at, org.bukkit.entity.TextDisplay.class, d -> {
            setup(d);
            d.text(net.kyori.adventure.text.Component.text("     "));
            d.setBackgroundColor(org.bukkit.Color.fromARGB(62, color.getRed(), color.getGreen(), color.getBlue()));
        });
    }

    private void setup(Display d) {
        d.setPersistent(false);
        d.setVisibleByDefault(false);
        d.setBrightness(new Display.Brightness(15, 15));
        d.setShadowRadius(0);
        d.setShadowStrength(0);
        d.setViewRange(4f);
        d.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        live.add(d);
    }

    public void show(Entity e, Player p) {
        p.showEntity(plugin, e);
    }

    public void show(Entity e, Collection<? extends Player> players) {
        for (Player p : players) p.showEntity(plugin, e);
    }

    public void hide(Entity e, Player p) {
        p.hideEntity(plugin, e);
    }

    public void remove(Entity e) {
        if (e == null) return;
        live.remove(e);
        e.remove();
    }

    public void removeAll() {
        for (Entity e : live) e.remove();
        live.clear();
    }

    /**
     * Sets a transformation, interpolated over {@code ticks}. Rotations are JOML radians:
     * {@code rotY} turns the model's +z axis toward (sin rotY, 0, cos rotY).
     */
    public static void transform(Display d, Vector3f translation, float rotY, float rotX, Vector3f scale, int ticks) {
        var rot = new Quaternionf().rotateY(rotY).rotateX(rotX);
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(translation, rot, scale, new Quaternionf(new AxisAngle4f())));
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities())
            if (e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE) && !live.contains(e)) e.remove();
    }
}
