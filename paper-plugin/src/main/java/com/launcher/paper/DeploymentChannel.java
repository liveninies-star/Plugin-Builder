package com.launcher.paper;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageRecipient;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Sends plugin messages to the Velocity plugin via the BungeeCord messaging channel.
 * Channel: launcher:main
 */
public class DeploymentChannel {

    private static final String CHANNEL = "launcher:main";

    private final JavaPlugin plugin;
    private final String velocityServer;

    public DeploymentChannel(JavaPlugin plugin, String velocityServer) {
        this.plugin = plugin;
        this.velocityServer = velocityServer;
    }

    /**
     * Sends a deployment request for the given map to the Velocity plugin.
     *
     * @param player the player who triggered the deployment (used as the message carrier and for feedback)
     * @param mapId  the map identifier
     */
    public void sendDeployRequest(Player player, String mapId) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("Deploy");
            out.writeUTF(mapId);
            out.writeUTF(player.getUniqueId().toString());
            player.sendPluginMessage(plugin, CHANNEL, bytes.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send deploy request: " + e.getMessage());
            player.sendMessage("§cFailed to send deployment request. Please try again.");
        }
    }

    /**
     * Asks the Velocity plugin for the current backend status.
     */
    public void sendStatusRequest(Player player) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("Status");
            out.writeUTF(player.getUniqueId().toString());
            player.sendPluginMessage(plugin, CHANNEL, bytes.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to send status request: " + e.getMessage());
        }
    }
}
