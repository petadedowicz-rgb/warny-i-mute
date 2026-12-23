package pl.warnmute;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class WarnMute extends JavaPlugin implements Listener {

    private final Map<UUID, Long> mutes = new ConcurrentHashMap<>();
    private final Set<String> blocked = Set.of("msg", "tell", "w", "me", "teammsg", "tm", "r", "reply");
    private File file;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        file = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        var section = data.getConfigurationSection("mutes");
        if (section != null) {
            for (String id : section.getKeys(false)) mutes.put(UUID.fromString(id), section.getLong(id));
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            getLogger().severe("Nie mozna zapisac data.yml: " + e.getMessage());
        }
    }

    // zwraca milisekundy albo -1, gdy zly format
    private long parseTime(String text) {
        if (!text.matches("[1-9]\\d{0,5}[smhd]")) return -1;
        long n = Long.parseLong(text.substring(0, text.length() - 1));
        return n * switch (text.charAt(text.length() - 1)) {
            case 's' -> 1000L;
            case 'm' -> 60_000L;
            case 'h' -> 3_600_000L;
            default -> 86_400_000L;
        };
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName();
        if (cmd.equals("warnconfig")) return configure(sender, args);
        if (args.length == 0) return false;

        OfflinePlayer target = Bukkit.getPlayerExact(args[0]);
        if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null) {
            sender.sendMessage("§cTaki gracz nie byl na serwerze.");
            return true;
        }
        UUID id = target.getUniqueId();
        String path = "warns." + id;
        int warns = data.getInt(path);
        Player online = target.getPlayer();

        switch (cmd) {
            case "warns" -> sender.sendMessage("§eWarny " + args[0] + ": " + warns);
            case "unwarn" -> {
                data.set(path, Math.max(0, warns - 1));
                save();
                sender.sendMessage("§aWarny " + args[0] + ": " + Math.max(0, warns - 1));
            }
            case "warn" -> {
                String reason = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "brak powodu";
                int limit = getConfig().getInt("limit-warnow", 5);
                warns++;
                announce("otrzymał warna", "Warna", target, reason, sender, Math.max(0, limit - warns));
                if (warns >= limit) {
                    String ban = getConfig().getString("komenda-bana", "ban %player% %czas% Limit Warnów")
                            .replace("%player%", target.getName())
                            .replace("%czas%", getConfig().getString("czas-bana", "2d"));
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), ban);
                    warns = 0;
                }
                data.set(path, warns);
                save();
            }
            case "mute" -> {
                long ms = args.length > 1 ? parseTime(args[1]) : -1;
                long until = ms < 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
                String reason = String.join(" ", Arrays.copyOfRange(args, Math.min(args.length, ms < 0 ? 1 : 2), args.length));
                mutes.put(id, until);
                data.set("mutes." + id, until);
                save();
                if (reason.isBlank()) reason = "brak powodu";
                int left = Math.max(0, getConfig().getInt("limit-warnow", 5) - warns);
                announce("został wyciszony", "Mute", target, reason, sender, left);
            }
            case "unmute" -> {
                mutes.remove(id);
                data.set("mutes." + id, null);
                save();
                sender.sendMessage("§aOdciszono " + args[0] + ".");
            }
        }
        return true;
    }

    private void announce(String action, String type, OfflinePlayer target, String reason,
                          CommandSender admin, int left) {
        String line = "<gradient:#ff0000:#ffaa00:#ffff00:#55ff55:#00ffff:#5555ff:#ff55ff>";
        String frame = "<newline>" + line + "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬</gradient><newline>";
        String text = frame
                + "       <bold><gradient:#00eaff:#8a5cff:#ff4fd8>✦ HITBOXMC ✦</gradient></bold><newline><newline>"
                + " <red>⚠ <white>Gracz <gold><nick></gold> " + action + "<newline>"
                + " <aqua>✎ Powód: <white><powod><newline>"
                + " <green>★ " + type + " nadał: <white><admin><newline>"
                + " <light_purple>⌛ Ilość warnów do bana: <yellow><ilosc>"
                + frame;
        Bukkit.broadcast(MiniMessage.miniMessage().deserialize(text,
                Placeholder.unparsed("nick", String.valueOf(target.getName())),
                Placeholder.unparsed("powod", reason),
                Placeholder.unparsed("admin", admin.getName()),
                Placeholder.unparsed("ilosc", String.valueOf(left))));
    }

    private boolean configure(CommandSender sender, String[] args) {
        if (args.length != 2) return false;
        if (args[0].equalsIgnoreCase("limit") && args[1].matches("[1-9]\\d{0,3}")) {
            getConfig().set("limit-warnow", Integer.parseInt(args[1]));
        } else if (args[0].equalsIgnoreCase("czas") && parseTime(args[1]) > 0) {
            getConfig().set("czas-bana", args[1]);
        } else {
            return false;
        }
        saveConfig();
        sender.sendMessage("§aZapisano ustawienie.");
        return true;
    }

    private boolean isMuted(Player player) {
        return mutes.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        if (isMuted(e.getPlayer())) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("§cJestes wyciszony.");
        }
    }

    @EventHandler
    public void onPrivateMessage(PlayerCommandPreprocessEvent e) {
        String name = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        name = name.substring(name.indexOf(':') + 1);
        if (blocked.contains(name) && isMuted(e.getPlayer())) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("§cJestes wyciszony.");
        }
    }
}
