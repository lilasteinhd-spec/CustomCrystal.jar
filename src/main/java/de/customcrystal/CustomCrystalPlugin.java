package de.customcrystal;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Crafter;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.List;

public final class CustomCrystalPlugin extends JavaPlugin implements Listener {

    private static final NamespacedKey VANILLA_KEY = NamespacedKey.minecraft("end_crystal");

    private NamespacedKey customKey;
    private Recipe originalRecipe;
    private ShapedRecipe customRecipe;
    private boolean blockCustomItems = true;

    @Override
    public void onEnable() {
        customKey = new NamespacedKey(this, "end_crystal");
        saveDefaultConfig();

        if (!loadSettings()) {
            getLogger().severe("Kein eigenes Rezept aktiv. End Crystals sind bis zum Reload nicht craftbar.");
        }
        applyRecipes();
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        if (Bukkit.isStopping() || customKey == null) {
            return;
        }
        Bukkit.removeRecipe(customKey);
        if (originalRecipe != null && Bukkit.getRecipe(VANILLA_KEY) == null) {
            Bukkit.addRecipe(originalRecipe);
        }
        Bukkit.updateRecipes();
    }

    // ---------- Config ----------

    /** Übernimmt die Config nur, wenn alle Werte gültig sind. */
    private boolean loadSettings() {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(new File(getDataFolder(), "config.yml"));
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("config.yml konnte nicht gelesen werden: " + e.getMessage());
            return false;
        }

        // Beide prüfen, damit alle Fehler auf einmal in der Konsole stehen
        Material block = readMaterial(config, "custom-block");
        Material center = readMaterial(config, "center-item");
        if (block == null || center == null) {
            return false;
        }

        customRecipe = buildRecipe(block, center);
        blockCustomItems = config.getBoolean("block-custom-items", true);
        return true;
    }

    private Material readMaterial(YamlConfiguration config, String path) {
        String name = config.getString(path);
        if (name == null) {
            getLogger().severe("'" + path + "' fehlt in der config.yml.");
            return null;
        }
        Material material = Material.matchMaterial(name);
        if (material == null || material.isAir() || !material.isItem()) {
            getLogger().severe("Ungültiges Material '" + name + "' bei '" + path + "'. Beispiel: OBSIDIAN");
            return null;
        }
        if (material == Material.END_CRYSTAL) {
            getLogger().severe("END_CRYSTAL ist bei '" + path + "' nicht erlaubt (Duplikationsgefahr).");
            return null;
        }
        return material;
    }

    // ---------- Rezept ----------

    private ShapedRecipe buildRecipe(Material block, Material center) {
        ShapedRecipe recipe = new ShapedRecipe(customKey, new ItemStack(Material.END_CRYSTAL, 1));
        recipe.shape(
                "DBD",
                "BMB",
                "DBD");
        recipe.setIngredient('D', new RecipeChoice.MaterialChoice(Material.DIAMOND));
        recipe.setIngredient('B', new RecipeChoice.MaterialChoice(block));
        recipe.setIngredient('M', new RecipeChoice.MaterialChoice(center));
        return recipe;
    }

    private void applyRecipes() {
        Bukkit.removeRecipe(customKey);

        Recipe vanilla = Bukkit.getRecipe(VANILLA_KEY);
        if (vanilla != null) {
            originalRecipe = vanilla;
            Bukkit.removeRecipe(VANILLA_KEY);
        }

        if (customRecipe != null && !Bukkit.addRecipe(customRecipe)) {
            getLogger().severe("Das eigene Rezept konnte nicht registriert werden.");
        }

        Bukkit.updateRecipes();
        Bukkit.getOnlinePlayers().forEach(this::discover);
    }

    private void discover(Player player) {
        if (customRecipe != null) {
            player.discoverRecipe(customKey);
        }
    }

    // ---------- Events ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        discover(event.getPlayer());
    }

    @EventHandler
    public void onResourcesReloaded(ServerResourcesReloadedEvent event) {
        applyRecipes();
    }

    /** Im Crafting-Feld darf ein End Crystal nur aus dem eigenen Rezept entstehen. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result == null || result.getType() != Material.END_CRYSTAL) {
            return;
        }
        boolean ownRecipe = event.getRecipe() instanceof Keyed keyed && keyed.getKey().equals(customKey);
        if (!ownRecipe || containsCustomItem(event.getInventory().getMatrix())) {
            event.getInventory().setResult(null);
        }
    }

    /** Der automatische Crafter darf gar keine End Crystals herstellen. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (event.getResult().getType() == Material.END_CRYSTAL
                || event.getRecipe().getKey().equals(customKey)) {
            event.setCancelled(true);
        }
    }

    private boolean containsCustomItem(ItemStack[] items) {
        if (!blockCustomItems) {
            return false;
        }
        for (ItemStack item : items) {
            if (item == null || !item.hasItemMeta()) {
                continue;
            }
            ItemMeta meta = item.getItemMeta();
            if (meta.hasItemModel() || meta.hasCustomModelDataComponent()
                    || !meta.getPersistentDataContainer().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // ---------- Befehl ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("customcrystal.admin")) {
            sender.sendMessage(ChatColor.RED + "Dafür hast du keine Berechtigung.");
            return true;
        }
        if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) {
            sender.sendMessage(ChatColor.YELLOW + "Benutzung: /" + label + " reload");
            return true;
        }
        if (loadSettings()) {
            applyRecipes();
            sender.sendMessage(ChatColor.GREEN + "CustomCrystal wurde neu geladen.");
        } else {
            sender.sendMessage(ChatColor.RED + "Config fehlerhaft, nichts geändert. Siehe Konsole.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("customcrystal.admin")
                && "reload".startsWith(args[0].toLowerCase())) {
            return List.of("reload");
        }
        return List.of();
    }
}
