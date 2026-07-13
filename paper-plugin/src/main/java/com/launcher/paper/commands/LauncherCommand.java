package com.launcher.paper.commands;

import com.launcher.paper.GuiConfig;
import com.launcher.paper.SyncState;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * /launcher command — configure GUI items for maps, versions and the join button.
 *
 * Map and version IDs are validated against the live SyncState, which is
 * automatically kept in sync with the Velocity plugin's authoritative catalogue.
 * No local duplicate list is maintained here.
 *
 * Usage:
 *   /launcher map <mapId> material <MATERIAL>
 *   /launcher map <mapId> name <display name>
 *   /launcher map <mapId> lore <line1> | <line2> | ...
 *   /launcher version <versionId> material <MATERIAL>
 *   /launcher version <versionId> name <display name>
 *   /launcher version <versionId> lore <line1> | <line2> | ...
 *   /launcher join material <MATERIAL>
 *   /launcher join name <display name>
 *   /launcher join lore <line1> | <line2> | ...
 *   /launcher reload
 */
public class LauncherCommand implements CommandExecutor, TabCompleter {

    private final GuiConfig guiConfig;
    private final SyncState syncState;

    public LauncherCommand(GuiConfig guiConfig, SyncState syncState) {
        this.guiConfig = guiConfig;
        this.syncState = syncState;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 1) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase();

        switch (sub) {
            case "map" -> {
                if (args.length < 4) { sendHelp(sender); return true; }
                String mapId = args[1];
                if (!syncState.getMapIds().contains(mapId)) {
                    sender.sendMessage(ChatColor.RED + "Unknown map: " + mapId
                            + ". Make sure it is defined in the Velocity plugin's maps.yml.");
                    return true;
                }
                handleItemConfig(sender, "map", mapId, args[2].toLowerCase(),
                        Arrays.copyOfRange(args, 3, args.length));
            }
            case "version" -> {
                if (args.length < 4) { sendHelp(sender); return true; }
                String versionId = args[1];
                if (!syncState.getVersionIds().contains(versionId)) {
                    sender.sendMessage(ChatColor.RED + "Unknown version: " + versionId
                            + ". Make sure it is defined in the Velocity plugin's versions.yml.");
                    return true;
                }
                handleItemConfig(sender, "version", versionId, args[2].toLowerCase(),
                        Arrays.copyOfRange(args, 3, args.length));
            }
            case "join" -> {
                if (args.length < 3) { sendHelp(sender); return true; }
                handleJoinConfig(sender, args[1].toLowerCase(),
                        Arrays.copyOfRange(args, 2, args.length));
            }
            case "reload" -> {
                guiConfig.load();
                sender.sendMessage(ChatColor.GREEN + "GUI item configuration reloaded.");
            }
            default -> sendHelp(sender);
        }
        return true;
    }

    private void handleItemConfig(CommandSender sender, String type, String id,
                                  String property, String[] valueArgs) {
        String joined = String.join(" ", valueArgs);
        switch (property) {
            case "material" -> {
                try {
                    Material mat = Material.valueOf(joined.toUpperCase());
                    if (type.equals("map")) guiConfig.setMapMaterial(id, mat);
                    else guiConfig.setVersionMaterial(id, mat);
                    sender.sendMessage(ChatColor.GREEN + "Set material for " + type + " '" + id + "' to " + mat.name());
                } catch (IllegalArgumentException e) {
                    sender.sendMessage(ChatColor.RED + "Unknown material: " + joined);
                }
            }
            case "name" -> {
                if (type.equals("map")) guiConfig.setMapName(id, joined);
                else guiConfig.setVersionName(id, joined);
                sender.sendMessage(ChatColor.GREEN + "Set name for " + type + " '" + id + "'.");
            }
            case "lore" -> {
                List<String> lines = Arrays.stream(joined.split("\\|"))
                        .map(String::trim)
                        .collect(Collectors.toList());
                if (type.equals("map")) guiConfig.setMapLore(id, lines);
                else guiConfig.setVersionLore(id, lines);
                sender.sendMessage(ChatColor.GREEN + "Set lore for " + type + " '" + id + "' ("
                        + lines.size() + " line(s)).");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown property '" + property
                    + "'. Use: material, name, lore");
        }
    }

    private void handleJoinConfig(CommandSender sender, String property, String[] valueArgs) {
        String joined = String.join(" ", valueArgs);
        switch (property) {
            case "material" -> {
                try {
                    Material mat = Material.valueOf(joined.toUpperCase());
                    guiConfig.setJoinMaterial(mat);
                    sender.sendMessage(ChatColor.GREEN + "Join button material set to " + mat.name());
                } catch (IllegalArgumentException e) {
                    sender.sendMessage(ChatColor.RED + "Unknown material: " + joined);
                }
            }
            case "name" -> {
                guiConfig.setJoinName(joined);
                sender.sendMessage(ChatColor.GREEN + "Join button name set.");
            }
            case "lore" -> {
                List<String> lines = Arrays.stream(joined.split("\\|"))
                        .map(String::trim)
                        .collect(Collectors.toList());
                guiConfig.setJoinLore(lines);
                sender.sendMessage(ChatColor.GREEN + "Join button lore set (" + lines.size() + " line(s)).");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown property. Use: material, name, lore");
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatColor.AQUA + "=== Launcher GUI Config ===");
        sender.sendMessage(ChatColor.YELLOW + "/launcher map <id> material <MATERIAL>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher map <id> name <text>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher map <id> lore <line1> | <line2>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher version <id> material <MATERIAL>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher version <id> name <text>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher version <id> lore <line1> | <line2>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher join material <MATERIAL>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher join name <text>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher join lore <line1> | <line2>");
        sender.sendMessage(ChatColor.YELLOW + "/launcher reload");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            completions.addAll(List.of("map", "version", "join", "reload"));
        } else if (args.length == 2) {
            // IDs come from SyncState — always reflects Velocity's current catalogue
            if (args[0].equalsIgnoreCase("map")) {
                completions.addAll(syncState.getMapIds());
            } else if (args[0].equalsIgnoreCase("version")) {
                completions.addAll(syncState.getVersionIds());
            } else if (args[0].equalsIgnoreCase("join")) {
                completions.addAll(List.of("material", "name", "lore"));
            }
        } else if (args.length == 3) {
            if (args[0].equalsIgnoreCase("map") || args[0].equalsIgnoreCase("version")) {
                completions.addAll(List.of("material", "name", "lore"));
            }
        }

        String partial = args[args.length - 1].toLowerCase();
        return completions.stream()
                .filter(c -> c.toLowerCase().startsWith(partial))
                .collect(Collectors.toList());
    }
}
