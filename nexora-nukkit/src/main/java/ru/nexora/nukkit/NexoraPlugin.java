package ru.nexora.nukkit;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.api.module.ModuleContext;
import ru.nexora.core.module.ModuleManager;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.players.PlayerModule;
import ru.nexora.players.model.PlayerProfile;
import ru.nexora.players.storage.PlayerRepository;
import ru.nexora.nukkit.commands.ServerCommandService;
import ru.nexora.nukkit.commands.RankCommandService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;

/**
 * Nukkit-MOT entry point. The adapter owns server lifecycle integration;
 * gameplay systems remain in independent NEXORA modules.
 */
public final class NexoraPlugin extends PluginBase {
    private static final UUID RANK_BADGE_PACK_ID = UUID.fromString("d39b8d5b-65c2-4c8f-9f31-1f30e0a2b100");

    private ModuleManager moduleManager;
    private SqliteDatabaseService database;
    private PlayerModule playerModule;
    private PlayerHudService hudService;
    private ServerCommandService commandService;
    private RankService rankService;
    private RankCommandService rankCommandService;
    private final java.util.Set<UUID> hudReads = new java.util.HashSet<>();
    private volatile boolean acceptingAsyncCallbacks = true;

    @Override
    public void onEnable() {
        acceptingAsyncCallbacks = true;
        try {
            Path dataDirectory = getDataFolder().toPath();
            Files.createDirectories(dataDirectory);

            database = new SqliteDatabaseService(dataDirectory.resolve("nexora.db"));
            ModuleContext context = new ModuleContext(dataDirectory, Logger.getLogger("NEXORA"), database);
            moduleManager = new ModuleManager(context);
            moduleManager.register(new BootstrapModule());
            playerModule = new PlayerModule();
            moduleManager.register(playerModule);
            moduleManager.enableAll();

            hudService = new PlayerHudService(dataDirectory.resolve("hud.properties"));
            rankService = new RankService(this, playerModule.rankRepository());
            rankCommandService = new RankCommandService(this, rankService);

            boolean badgePackAvailable = isRankBadgePackLoaded();
            if (badgePackAvailable) {
                getLogger().info("NEXORA rank badge resource pack is present in the server resource stack.");
            } else {
                getLogger().warning("NEXORA rank badge resource pack was NOT found in the server resource stack. Chat will use readable text prefixes instead of missing-glyph symbols. Check the installed JAR contains assets/resource_pack/manifest.json and font/glyph_E2.png.");
            }
            getServer().getPluginManager().registerEvents(new RankChatListener(rankService, badgePackAvailable), this);

            commandService = new ServerCommandService(this, dataDirectory);
            getServer().getPluginManager().registerEvents(commandService, this);
            // Bind the declared plugin.yml commands explicitly. This avoids relying on
            // PluginCommand's implicit executor and makes missing registrations visible.
            for (String commandName : new String[]{"balance", "spawn", "setspawn", "delspawn", "msg", "reply", "online", "ping", "rules", "heal", "feed", "broadcast", "help", "rank", "ranks", "staffranks", "setrank", "delrank"}) {
                var registered = getCommand(commandName);
                if (registered == null) {
                    getLogger().warning("Command '" + commandName + "' was not registered from plugin.yml; use /NEXORA:" + commandName + " if another plugin owns its label.");
                } else if (registered instanceof cn.nukkit.command.PluginCommand<?> pluginCommand) {
                    pluginCommand.setExecutor(this);
                }
            }
            getServer().getPluginManager().registerEvents(
                    new PlayerJoinListener(this, playerModule.repository(), hudService, rankService), this);
            getServer().getPluginManager().registerEvents(
                    new PlayerCombatListener(this, playerModule.repository(), hudService), this);

            getServer().getScheduler().scheduleRepeatingTask(this, () -> {
                for (Player online : getServer().getOnlinePlayers().values()) refreshPlayerHud(online);
            }, 200);
            getLogger().info("NEXORA Foundation 0.6 enabled on Nukkit-MOT.");
            getLogger().info("NEXORA UI resource pack loaded: "+uiPackLoaded());
        } catch (Exception exception) {
            acceptingAsyncCallbacks = false;
            getLogger().error("NEXORA failed to initialize; disabling plugin: " + exception);
            if (moduleManager != null) {
                moduleManager.disableAll();
            }
            if (database != null) {
                database.close();
            }
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private boolean isRankBadgePackLoaded() {
        for (var pack : getServer().getResourcePackManager().getResourceStack()) {
            if (RANK_BADGE_PACK_ID.equals(pack.getPackId())) return true;
        }
        return false;
    }

    public boolean uiPackLoaded(){
        return getServer().getResourcePackManager().getPackById(VisualTheme.PACK_ID)!=null;
    }
    public boolean uiGlyphs(Player p){return hudService!=null&&hudService.rich(p);}
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if(command.getName().equalsIgnoreCase("uistyle")){
            if(!(sender instanceof Player p)||args.length>0&&args[0].equalsIgnoreCase("status")){
                sender.sendMessage(VisualTheme.BRAND+" §8» §fРесурс-пак GUI: "+(uiPackLoaded()?"§aзагружен":"§cне загружен"));
                return true;
            }
            if(hudService==null)return true;
            if(!VisualTheme.packLoaded(p)){
                p.sendMessage("§eРесурс-пак GUI недоступен. Используется обычное оформление.");return true;
            }
            try{
                boolean enabled=hudService.toggleStyle(p);
                p.sendMessage(VisualTheme.BRAND+" §8» §fИконки интерфейса: "+(enabled?"§aвключены":"§7выключены"));
                refreshPlayerHud(p);
            }catch(java.io.IOException e){p.sendMessage("§cНе удалось сохранить настройку.");}
            return true;
        }
        if (command.getName().equalsIgnoreCase("hud") && sender instanceof Player p) {
            if (hudService != null) {
                try { boolean enabled = hudService.toggle(p);
                    p.sendMessage("§5§lNEXORA §r§8» §fСкорборд: " + (enabled ? "§aвключён" : "§7выключен"));
                    if (enabled) refreshPlayerHud(p);
                } catch (java.io.IOException error) { p.sendMessage("§cНе удалось сохранить настройку."); }
            }
            return true;
        }
        if (rankCommandService != null && rankCommandService.handle(sender, command.getName(), args)) return true;
        if (commandService != null && commandService.handle(sender, command.getName(), label, args)) return true;
        if (!command.getName().equalsIgnoreCase("balance")) return false;
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cЭта команда доступна только игроку.");
            return true;
        }

        UUID uuid = player.getUniqueId();
        PlayerRepository repository = playerModule.repository();
        player.sendMessage("§7Загружаем баланс...");

        repository.find(uuid).whenComplete((result, error) -> {
            if (!acceptingAsyncCallbacks) return;
            try {
                getServer().getScheduler().scheduleTask(this, () -> {
                    if (!acceptingAsyncCallbacks) return;
                    Player online = getServer().getPlayer(uuid).orElse(null);
                    if (online == null) return;

                    if (error != null) {
                        getLogger().error("Failed to read balance for " + uuid, unwrap(error));
                        online.sendMessage("§cНе удалось получить баланс. Попробуйте позже.");
                        return;
                    }

                    if (result.isEmpty()) {
                        online.sendMessage("§cПрофиль ещё не загружен. Перезайдите на сервер.");
                        return;
                    }

                    PlayerProfile profile = result.get();
                    if (hudService != null) hudService.update(online, profile, rankService == null ? ru.nexora.players.model.RankDefinition.get("default") : rankService.rank(uuid));
                    online.sendMessage("§6Ваш баланс: §e" + profile.balance() + " §6монет");
                });
            } catch (RuntimeException schedulingError) {
                if (acceptingAsyncCallbacks) {
                    getLogger().error("Could not schedule balance response for " + uuid, schedulingError);
                }
            }
        });
        return true;
    }

    public java.util.concurrent.CompletableFuture<java.util.Optional<PlayerProfile>> gameplayProfile(UUID id) {
        if (!acceptingAsyncCallbacks || playerModule == null)
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Foundation disabled"));
        return playerModule.repository().find(id);
    }
    public java.util.concurrent.CompletableFuture<java.util.List<ru.nexora.players.storage.PlayerRepository.TopEntry>> gameplayTop(
            ru.nexora.players.storage.PlayerRepository.TopMetric metric,int limit) {
        if (!acceptingAsyncCallbacks || playerModule == null)
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Foundation disabled"));
        return playerModule.repository().top(metric,limit);
    }
    public ru.nexora.api.database.DatabaseService gameplayDatabase() {
        if (!acceptingAsyncCallbacks || database == null) throw new IllegalStateException("Foundation disabled");
        return database;
    }
    public ru.nexora.players.storage.GameplayRepository gameplay() {
        if(!acceptingAsyncCallbacks||playerModule==null)throw new IllegalStateException("Foundation disabled");
        return playerModule.gameplay();
    }
    public void refreshGameplayProfile(Player player) {
        if(player.isOnline()&&rankService!=null)rankService.load(player);
    }
    public ru.nexora.players.model.RankDefinition gameplayRank(UUID id) {
        return rankService==null?ru.nexora.players.model.RankDefinition.get("default"):rankService.rank(id);
    }
    public java.util.concurrent.CompletableFuture<Void> adjustGameplayBalance(UUID id,long amount,String token) {
        if(!acceptingAsyncCallbacks||playerModule==null)
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Foundation disabled"));
        return playerModule.repository().adjustGameplay(id,amount,token).thenRun(()->{
            if(acceptingAsyncCallbacks)try{getServer().getScheduler().scheduleTask(this,()->{
                if(acceptingAsyncCallbacks)getServer().getPlayer(id).ifPresent(this::refreshPlayerHud);
            });}catch(RuntimeException ignored){}
        });
    }
    public java.util.concurrent.CompletableFuture<Void> transferGameplayBalance(UUID from, UUID to, long amount) {
        if (!acceptingAsyncCallbacks || playerModule == null)
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Foundation disabled"));
        return playerModule.repository().transfer(from,to,amount).thenRun(() -> {
            if (acceptingAsyncCallbacks) try {
                getServer().getScheduler().scheduleTask(this, () -> {
                    if(acceptingAsyncCallbacks) {
                        getServer().getPlayer(from).ifPresent(this::refreshPlayerHud);
                        getServer().getPlayer(to).ifPresent(this::refreshPlayerHud);
                    }
                });
            } catch(RuntimeException ignored) {}
        });
    }

    /** Integration point for separately packaged gameplay modules. Rewards share
     * the existing SQLite balance, ledger and atomic UTC daily cap. */
    public java.util.concurrent.CompletableFuture<Long> rewardHarvest(UUID playerId, long amount, long dailyCap) {
        if (!acceptingAsyncCallbacks || playerModule == null)
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Foundation disabled"));
        return playerModule.repository().rewardHarvest(playerId, amount, dailyCap).thenApply(awarded -> {
            if (awarded > 0 && acceptingAsyncCallbacks) {
                try {
                    getServer().getScheduler().scheduleTask(this, () -> {
                        if (acceptingAsyncCallbacks) getServer().getPlayer(playerId).ifPresent(this::refreshPlayerHud);
                    });
                } catch (RuntimeException ignored) { /* balance already durably committed */ }
            }
            return awarded;
        });
    }

    public void refreshPlayerHud(Player player) {
        if (playerModule == null || hudService == null || rankService == null) return;
        UUID uuid = player.getUniqueId();
        if (!hudReads.add(uuid)) return;
        playerModule.repository().find(uuid).thenCombine(playerModule.gameplay().coins(uuid),
                (profile, wallet) -> new java.util.AbstractMap.SimpleImmutableEntry<>(profile, wallet))
            .whenComplete((result, error) -> {
                if (!acceptingAsyncCallbacks) return;
                getServer().getScheduler().scheduleTask(this, () -> {
                    hudReads.remove(uuid);
                    Player online = getServer().getPlayer(uuid).orElse(null);
                    if (online != null && acceptingAsyncCallbacks && error == null && result.getKey().isPresent()) {
                        hudService.update(online, result.getKey().get(), rankService.rank(uuid), result.getValue());
                    }
                });
            });
    }

    boolean acceptsAsyncCallbacks() {
        return acceptingAsyncCallbacks;
    }

    private Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null
                ? error.getCause() : error;
    }

    @Override
    public void onDisable() {
        acceptingAsyncCallbacks = false;
        if (hudService != null) {
            for (Player online : getServer().getOnlinePlayers().values()) hudService.hide(online);
            hudService = null;
        }
        if (moduleManager != null) {
            moduleManager.disableAll();
        }
        commandService = null;
        rankCommandService = null;
        rankService = null;
        if (database != null) {
            database.close();
            database = null;
        }
        getLogger().info("NEXORA stopped.");
    }

    private static final class BootstrapModule implements ru.nexora.api.module.NexoraModule {
        @Override
        public String name() {
            return "foundation-bootstrap";
        }

        @Override
        public void onEnable(ModuleContext context) {
            context.logger().info("NEXORA module lifecycle is ready.");
        }

        @Override
        public void onDisable() {
            // Feature modules will release their own resources here.
        }
    }
}
