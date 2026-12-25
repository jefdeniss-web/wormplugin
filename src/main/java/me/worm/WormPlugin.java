package me.worm;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class WormPlugin extends JavaPlugin implements Listener {
    // Ломаются только эти природные блоки
    private static final Set<Material> NATURAL = EnumSet.of(
            Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL,
            Material.STONE, Material.DEEPSLATE, Material.GRANITE, Material.DIORITE,
            Material.ANDESITE, Material.TUFF, Material.GRAVEL, Material.SAND, Material.RED_SAND,
            Material.SANDSTONE, Material.SNOW, Material.SNOW_BLOCK, Material.SHORT_GRASS,
            Material.NETHERRACK, Material.BASALT, Material.BLACKSTONE, Material.SOUL_SAND,
            Material.SOUL_SOIL, Material.CRIMSON_NYLIUM, Material.WARPED_NYLIUM);

    private static final List<Material> SOIL = List.of(
            Material.DIRT, Material.COARSE_DIRT, Material.COARSE_DIRT, Material.ROOTED_DIRT, Material.GRAVEL);

    private int stage;
    private int seconds;
    private boolean dirty;
    private List<String> holes;
    private static final long BIG_HOLE_EVERY = 5L * 60 * 60 * 1000; // 5 часов

    @Override
    public void onEnable() {
        stage = getConfig().getInt("stage");
        holes = new ArrayList<>(getConfig().getStringList("holes"));
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    private void tick() {
        seconds++;
        if (dirty && seconds % 300 == 0) saveHoles();
        Location egg = getConfig().getLocation("egg");
        if (stage == 1 && System.currentTimeMillis() - getConfig().getLong("lastHole") >= BIG_HOLE_EVERY) bigHole();
        if (stage >= 2 && stage <= 4 && seconds % (stage >= 3 ? 10 : 30) == 0) makeHoles(1);
        if (stage == 4 && egg != null) {
            for (Player p : egg.getWorld().getPlayers()) {
                if (p.getLocation().distance(egg) <= 6) p.damage(1.0);
            }
        }
    }

    private void makeHoles(int perPlayer) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : Bukkit.getOnlinePlayers()) {
            World w = p.getWorld();
            World.Environment env = w.getEnvironment();
            if (env == World.Environment.THE_END) continue;
            if (env == World.Environment.NETHER && stage < 3) continue;
            for (int i = 0; i < perPlayer; i++) {
                double angle = r.nextDouble(Math.PI * 2);
                double dist = r.nextDouble(8, 30);
                int x = p.getLocation().getBlockX() + (int) (Math.cos(angle) * dist);
                int z = p.getLocation().getBlockZ() + (int) (Math.sin(angle) * dist);
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                if (env == World.Environment.NETHER) ceilingHole(w, x, p.getLocation().getBlockY() + 2, z);
                else groundHole(w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES));
            }
        }
        dirty = true;
    }

    // Один провал 15x10 возле случайного игрока в обычном мире
    private void bigHole() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.removeIf(p -> p.getWorld().getEnvironment() != World.Environment.NORMAL);
        if (players.isEmpty()) return; // подождём, пока кто-то зайдёт
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Player p = players.get(r.nextInt(players.size()));
        double angle = r.nextDouble(Math.PI * 2);
        double dist = r.nextDouble(20, 35);
        World w = p.getWorld();
        int x = p.getLocation().getBlockX() + (int) (Math.cos(angle) * dist);
        int z = p.getLocation().getBlockZ() + (int) (Math.sin(angle) * dist);
        for (int dx = -11; dx <= 11; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                // Овал примерно 15x10 с рваным краем
                double d = Math.pow(dx / 7.5, 2) + Math.pow(dz / 5.0, 2) + r.nextDouble(-0.15, 0.15);
                if (d > 2.1) continue;
                int top = w.getHighestBlockYAt(x + dx, z + dz);
                if (d <= 1) {
                    for (int y = top; y >= w.getMinHeight(); y--) digDeep(w.getBlockAt(x + dx, y, z + dz));
                    continue;
                }
                Block ground = w.getHighestBlockAt(x + dx, z + dz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (ground.isLiquid() || ground.getState() instanceof TileState
                        || !NATURAL.contains(ground.getType())) continue;
                if (d <= 1.35) { // осыпавшийся склон
                    int drop = r.nextInt(1, 4);
                    for (int i = 0; i < drop; i++) digDeep(ground.getRelative(0, -i, 0));
                    Block floor = ground.getRelative(0, -drop, 0);
                    if (NATURAL.contains(floor.getType())) put(floor, soil());
                } else { // выброшенная земля вокруг
                    put(ground, soil());
                    Block above = ground.getRelative(0, 1, 0);
                    if (r.nextDouble() < 0.7 && (above.getType().isAir() || above.getType() == Material.SHORT_GRASS)) {
                        put(above, soil());
                        if (d < 1.65 && r.nextBoolean() && above.getRelative(0, 1, 0).getType().isAir())
                            put(above.getRelative(0, 1, 0), soil());
                    }
                }
            }
        }
        getConfig().set("lastHole", System.currentTimeMillis());
        saveHoles();
    }

    @Override
    public void onDisable() {
        saveHoles();
    }

    private void saveHoles() {
        dirty = false;
        getConfig().set("holes", holes);
        saveConfig();
    }

    private void groundHole(Block top) {
        int depth = ThreadLocalRandom.current().nextInt(4, 10);
        for (int dy = 1; dy >= -depth; dy--)
            for (int dx = 0; dx <= 1; dx++)
                for (int dz = 0; dz <= 1; dz++)
                    dig(top.getRelative(dx, dy, dz));
    }

    private void ceilingHole(World w, int x, int y, int z) {
        for (int up = 0; up < 40 && y + up < w.getMaxHeight(); up++) {
            if (w.getBlockAt(x, y + up, z).getType().isAir()) continue;
            for (int dy = 0; dy < 8; dy++)
                for (int dx = 0; dx <= 1; dx++)
                    for (int dz = 0; dz <= 1; dz++)
                        dig(w.getBlockAt(x + dx, y + up + dy, z + dz));
            return;
        }
    }

    private void dig(Block b) {
        if (!NATURAL.contains(b.getType())) return;
        holes.add(b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ() + "," + b.getType().name());
        b.setType(Material.AIR, false);
    }

    // Провал до бедрока: убирает всё, кроме бедрока, сундуков и других блоков с данными, и рамок портала
    private void digDeep(Block b) {
        Material type = b.getType();
        if (type.isAir() || type == Material.BEDROCK || type == Material.END_PORTAL_FRAME
                || b.getState() instanceof TileState || isEgg(b)) return;
        holes.add(b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ() + "," + type.name());
        b.setType(Material.AIR, false);
    }

    private Material soil() {
        return SOIL.get(ThreadLocalRandom.current().nextInt(SOIL.size()));
    }

    // Ставит блок и запоминает, что было на этом месте
    private void put(Block b, Material type) {
        holes.add(b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ() + "," + b.getType().name());
        b.setType(type, false);
    }

    private boolean isEgg(Block b) {
        Location egg = getConfig().getLocation("egg");
        return egg != null && egg.getBlock().equals(b);
    }

    private void removeEgg() {
        Location egg = getConfig().getLocation("egg");
        if (egg != null && egg.getBlock().getType() == Material.DRAGON_EGG) egg.getBlock().setType(Material.AIR);
    }

    private void removeWorm() {
        for (World w : Bukkit.getWorlds())
            for (Silverfish s : w.getEntitiesByClass(Silverfish.class))
                if (s.getScoreboardTags().contains("story_worm")) s.remove();
    }

    private void placeEgg(Player p) {
        if (getConfig().getLocation("egg") != null) return;
        Block b = p.getLocation().getBlock().getRelative(p.getFacing(), 2);
        b.setType(Material.DRAGON_EGG, false);
        getConfig().set("egg", b.getLocation());
    }

    private void hatch() {
        Location egg = getConfig().getLocation("egg");
        if (egg == null) return;
        removeEgg();
        Location spot = egg.clone().add(0.5, 0, 0.5);
        egg.getWorld().playSound(spot, Sound.ENTITY_TURTLE_EGG_HATCH, 2f, 0.6f);
        Silverfish worm = egg.getWorld().spawn(spot, Silverfish.class);
        worm.setCustomName("Маленький червь");
        worm.setCustomNameVisible(true);
        worm.setRemoveWhenFarAway(false);
        worm.addScoreboardTag("story_worm");
    }

    private void restore() {
        for (int i = holes.size() - 1; i >= 0; i--) {
            String[] s = holes.get(i).split(",");
            World w = Bukkit.getWorld(s[0]);
            if (w == null) continue;
            Block b = w.getBlockAt(Integer.parseInt(s[1]), Integer.parseInt(s[2]), Integer.parseInt(s[3]));
            if (b.getType().isAir() || b.isLiquid() || SOIL.contains(b.getType())) b.setType(Material.valueOf(s[4]), false);
        }
        holes.clear();
        getConfig().set("holes", null);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length != 1) return false;
        if (args[0].equalsIgnoreCase("reset")) {
            stage = 0;
            removeEgg();
            removeWorm();
            restore();
            getConfig().set("egg", null);
        } else {
            int next;
            try { next = Integer.parseInt(args[0]); } catch (NumberFormatException e) { return false; }
            if (next < 1 || next > 5) return false;
            if (next >= 2 && getConfig().getLocation("egg") == null && !(sender instanceof Player)) {
                sender.sendMessage("Сначала поставь яйцо: введи команду в игре.");
                return true;
            }
            stage = next;
            removeWorm();
            if (stage == 1) {
                removeEgg();
                getConfig().set("egg", null);
            } else if (sender instanceof Player p) placeEgg(p);
            if (stage == 1) bigHole();
            if (stage == 3) makeHoles(8);
            if (stage == 5) hatch();
        }
        getConfig().set("stage", stage);
        saveConfig();
        sender.sendMessage("Стадия: " + stage);
        return true;
    }

    // Яйцо нельзя сломать, толкнуть, взорвать или телепортировать кликом
    @EventHandler
    public void onClick(PlayerInteractEvent e) {
        if (e.getClickedBlock() != null && isEgg(e.getClickedBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (isEgg(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onPhysics(BlockPhysicsEvent e) {
        if (isEgg(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onPiston(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(this::isEgg)) e.setCancelled(true);
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::isEgg); }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::isEgg); }

    // Червь не прячется в камень
    @EventHandler
    public void onBurrow(EntityChangeBlockEvent e) {
        if (e.getEntity().getScoreboardTags().contains("story_worm")) e.setCancelled(true);
    }
}
