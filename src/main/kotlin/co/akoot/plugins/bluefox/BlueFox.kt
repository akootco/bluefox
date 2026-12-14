package co.akoot.plugins.bluefox

import co.akoot.plugins.bluefox.api.FoxConfig
import co.akoot.plugins.bluefox.api.FoxPlugin
import co.akoot.plugins.bluefox.api.LegacyWarp
import co.akoot.plugins.bluefox.api.Profile
import co.akoot.plugins.bluefox.api.economy.Market
import co.akoot.plugins.bluefox.commands.*
import co.akoot.plugins.bluefox.extensions.legacyName
import co.akoot.plugins.bluefox.extensions.mightBeUser
import co.akoot.plugins.bluefox.extensions.profile
import co.akoot.plugins.bluefox.listeners.BlueFoxListener
import co.akoot.plugins.bluefox.util.*
import co.akoot.plugins.bluefox.util.Color
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import net.coreprotect.CoreProtect
import net.coreprotect.CoreProtectAPI
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.JDA
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.entities.Icon
import net.dv8tion.jda.api.entities.MessageEmbed
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel
import net.dv8tion.jda.api.requests.GatewayIntent
import net.kyori.adventure.text.format.TextColor
import net.luckperms.api.LuckPerms
import org.bukkit.*
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.geysermc.api.Geyser
import org.geysermc.api.GeyserApiBase
import org.intellij.lang.annotations.Language
import java.io.File
import java.sql.Connection
import java.sql.PreparedStatement
import java.util.*
import kotlin.random.Random

class BlueFox : FoxPlugin("bluefox") {

    companion object {
        lateinit var auth: FoxConfig
        lateinit var server: Server
        lateinit var spawnLocation: Location
        lateinit var instance: BlueFox

        var world: World? = null
        var geyser: GeyserApiBase? = null
        var co: CoreProtectAPI? = null
        var db: Connection? = null
        var jda: JDA? = null
        var guild: Guild? = null
        val channels: MutableMap<String, TextChannel> = mutableMapOf()
        var lp: LuckPerms? = null

        val consoleId: UUID = UUID.fromString("00000000-0000-0000-0000-000000000000")

        var cachedOfflinePlayerNames = mutableSetOf<String>()
        val profiles = mutableMapOf<UUID, Profile>()

        val onlinePlayers get() = server.onlinePlayers
        val onlinePlayerNames: List<String>
            get() {
                val list = mutableListOf<String>()
                list.addAll(onlinePlayerUsernames)
                list.addAll(onlinePlayers.mapNotNull { it.profile.alias.takeIf { alias -> alias.isNotBlank() } })
                onlinePlayers.forEach { list.addAll(it.profile.aliases) }
                return list
            }
        val onlinePlayerUsernames get() = server.onlinePlayers.map { it.name }

        fun callEvent(event: Event) {
            Bukkit.getPluginManager().callEvent(event)
        }

        fun getPlayer(name: String, exact: Boolean = false): Player? {
            return if (exact) server.onlinePlayers.find { it.name.equals(name, true) }
            else server.onlinePlayers.find {
                it.name.mightBeUser(name) || it.profile.alias.equals(
                    name,
                    true
                ) || it.profile.aliases.find { alias -> alias.equals(name, true) } != null
            }
        }

        fun getPlayers(playerNames: String, exact: Boolean = false): List<Player> {
            val playerNames =
                playerNames.split(",", ", ", ", and ", " and ", " ", "/", " / ", "&", " & ", ignoreCase = true)
            return playerNames.mapNotNull { getPlayer(it, exact) }
        }

        fun getOfflinePlayer(name: String, exact: Boolean = false): OfflinePlayer? {
            return if (exact) cachedOfflinePlayerNames.find { it.equals(name, true) }
                ?.let { server.getOfflinePlayer(it) }
            else cachedOfflinePlayerNames.find { it.mightBeUser(name) }?.let { server.getOfflinePlayer(it) }
        }

        fun createPlayerEmoji(player: OfflinePlayer, name: String? = null): Boolean {
            val username = player.name ?: return false
            val url = "https://maltsburg.com/head/$username/64"
            val bytes = IOUtil.getBytes(url) ?: return false
            guild?.createEmoji(name ?: username.removePrefix("."), Icon.from(bytes))?.apply { queue() } ?: return false
            return true
        }

        fun key(key: String): NamespacedKey {
            return NamespacedKey(instance, key)
        }

        fun getLegacyWorld(legacyName: String): World? {
            val name = when (legacyName) {
                "nether" -> "world_nether"
                "end" -> "world_the_end"
                else -> legacyName
            }
            return Bukkit.getWorld(name)
        }

        fun generateToken(): String {
            var token = ""
            for (i in 0..15) {
                if (i != 0 && i % 4 == 0) token += '-'
                token += Random.nextInt(65, 91).toChar().toString()
            }
            return token
        }

        @Throws(Exception::class)
        fun query(@Language("SQL") sql: String, vararg autoGeneratedKeys: Int): PreparedStatement {
            val db = db ?: throw Exception("Database is not connected!")
            return db.prepareStatement(sql.trimIndent(), autoGeneratedKeys)
        }

        fun getOfflinePlayer(uuid: UUID): OfflinePlayer? {
            return server.getOfflinePlayer(uuid).takeIf { it.hasPlayedBefore() }
        }

        fun getLinkedPlayer(id: Long): OfflinePlayer? {
            query("""
                SELECT player FROM discord_id WHERE id = ?
            """).use { statement ->
                statement.setLong(1, id)
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    val playerId =  resultSet.getInt(1)
                    return getPlayer(playerId)
                }
            }
        }

        fun getPlayer(id: Int): OfflinePlayer? {
            query("""
                SELECT uuid from player_id WHERE id = ?
            """).use { statement ->
                statement.setInt(1, id)
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    val uuid =  resultSet.getString(1)?.let { UUID.fromString(it) }
                    return uuid?.let { getOfflinePlayer(it) }
                }
            }
        }

        fun getDiscordToken(config: FoxConfig): String? {
            val token = config.getString("discord.token")
            if (token == null) {
                instance.logger.severe("Invalid Discord Token in auth.conf, Discord features disabled.")
            }
            return token
        }

        fun getJDA(token: String, intent: GatewayIntent, vararg intents: GatewayIntent): JDA? {
            val builder = JDABuilder.createDefault(token)
            builder.enableIntents(intent, *intents)
            return try {
                builder.build()
            } catch (e: Exception) {
                instance.logger.severe("Could not load JDA, Discord features disabled.")
                e.printStackTrace()
                null
            }
        }
    }

    val legacyWarps get() = loadLegacyWarps()
    private val palettesConfig = registerConfig("palettes")
    private val colorsConfig = registerConfig("colors")
    val palettes = palettesConfig.getKeys().associateWith {
        palettesConfig.getStringList(it).mapNotNull(TextColor::fromHexString)
    }
    val colors = colorsConfig.getKeys().associateWith {
        colorsConfig.getString(it)?.let(TextColor::fromHexString) ?: Color.White
    }

    fun getCoreProtect(): CoreProtectAPI? {
        val plugin = server.pluginManager.getPlugin("CoreProtect")

        // Check that CoreProtect is loaded
        if (plugin == null || plugin !is CoreProtect) {
            return null
        }

        // Check that the API is enabled
        val coreProtect = plugin.api
        if (!coreProtect.isEnabled) {
            return null
        }

        // Check that a compatible version of the API is loaded
        if (coreProtect.APIVersion() < 10) {
            return null
        }

        return coreProtect
    }

    private fun getGeyser(): GeyserApiBase? {
        server.pluginManager.getPlugin("Geyser-Spigot") ?: return null
        return Geyser.api()
    }

    private lateinit var mainDataSource: HikariDataSource
    private fun setupDatabases() {
        try {
            val hikariConfig = HikariConfig().apply {
                jdbcUrl = "jdbc:mysql://${auth.getString("mysql.url")}:3306/${auth.getString("mysql.database")}"
                username = auth.getString("mysql.username")
                password = auth.getString("mysql.password")
                driverClassName = "com.mysql.cj.jdbc.Driver"
                maximumPoolSize = 10
                minimumIdle = 2
                idleTimeout = 10000
                connectionTimeout = 30000
            }
            mainDataSource = HikariDataSource(hikariConfig)
            db = mainDataSource.connection
            //logger.info("Database - Loaded $userCount users.")
        } catch (_: Exception) {
            logger.severe("Failed to connect to the database, related features disabled.")
        }
    }

    fun getJarFilesInPluginsFolder(): List<String> {
        val candidates = mutableListOf<String>()
        val files = server.pluginsFolder.listFiles() ?: return listOf()
        for (file in files) {
            if (file.isDirectory || !file.name.endsWith(".jar")) continue
            candidates += file.name
        }
        return candidates
    }

    /**
     * Load a plugin
     *
     * @param pluginName The name of the plugin
     * @return Whether the plugin was loaded
     */
    fun loadPlugin(pluginName: String): Boolean {
        val pluginFile = server.pluginsFolder.resolve("$pluginName.jar")
        if (name !in getJarFilesInPluginsFolder()) return false
        if (!IOUtil.jarContainsFile(pluginFile.absolutePath, "plugin.yml")) return false
        runCatching {
            server.pluginManager.loadPlugin(pluginFile)
            return true
        }
        return false
    }

    /**
     *
     * Unload a plugin, if it is loaded
     *
     * @param pluginName The name of the plugin
     * @return Whether the plugin was unloaded
     *
     * Turns out loading plugins is easy, unloading them takes some work!
     *
     * As per instructions:
     *     Remove the plugin from the list of plugins on the server.
     *     Remove the plugin name from the list of plugin names on the server.
     *     Remove the plugin commands from the command map and known commands.
     *     Unregister all listeners.
     *     Set specific fields to null in the plugin classloader. (At least plugin and pluginInit. If you want to be on the safe side, iterate over all of them.)
     *     Close the class loader. // Optional, but a safe step to take.
     *     Collect garbage.
     *
     */
    fun unloadPlugin(pluginName: String): Boolean {

        val pluginManager = server.pluginManager
        val plugin = pluginManager.getPlugin(pluginName) ?: return false

        // Disable the plugin
        pluginManager.disablePlugin(plugin)

        runCatching {
            // Get the plugin manager and field for the plugins map
            val pluginManagerClass = pluginManager.javaClass
            val pluginsField = pluginManagerClass.getDeclaredField("plugins")
            val lookupNamesField = pluginManagerClass.getDeclaredField("lookupNames")
            val commandMapField = pluginManagerClass.getDeclaredField("commandMap")
            val listenersField = pluginManagerClass.getDeclaredField("listeners")

            pluginsField.isAccessible = true
            lookupNamesField.isAccessible = true
            commandMapField.isAccessible = true
            listenersField.isAccessible = true

            val plugins = pluginsField.get(pluginManager) as MutableList<*>
            val lookupNames = lookupNamesField.get(pluginManager) as MutableMap<*, *>
            val commandMap = commandMapField.get(pluginManager)
            val listeners = listenersField.get(pluginManager) as MutableMap<*, *>

            // Remove from plugins and lookupNames
            plugins.remove(plugin)
            lookupNames.remove(plugin.name)

            // Remove commands
            val knownCommandsField = commandMap.javaClass.getDeclaredField("knownCommands")
            knownCommandsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val knownCommands = knownCommandsField.get(commandMap) as MutableMap<String, *>
            knownCommands.entries.removeIf { it.value?.javaClass?.name?.startsWith(plugin.javaClass.name) == true }

            // Unregister event listeners
            listeners.entries.removeIf { it.key?.javaClass?.name?.startsWith(plugin.javaClass.name) == true }

            // Unload class loader
            val pluginClassLoader = plugin.javaClass.classLoader
            if (pluginClassLoader is java.net.URLClassLoader) {
                pluginClassLoader.close()
            }

            System.gc() // Garbage Collection
            return true
        }

        return false
    }

    override fun load() {
        instance = this
        BlueFox.server = server
        world = server.getWorld("world")
        setupDatabases()
        try {
            Market.load()
        } catch (_: Exception) {
            println("Could not connect to market database!")
        }
        cachedOfflinePlayerNames = server.offlinePlayers.mapNotNull { it.name }.toMutableSet()
        loadLegacyWarps()
        logger.info("Good day!")

        loop(30.minutes, 30.minutes) {
            profiles.clear()
        }

        co = getCoreProtect()
        geyser = getGeyser()
        jda = getJDA()

        async {
            jda?.awaitReady()
            guild = settings.getLong("discord.guild")?.let { jda?.getGuildById(it) }
            guild ?: logger.severe("Invalid Guild ID in settings.conf, Discord features disabled.")
            guild?.textChannels?.forEach {
                channels += it.name to it
            }
            logger.info("[JDA] Logged in as ${jda?.selfUser?.effectiveName}")
            logger.info { "[JDA] Found ${channels.size} channels" }
        }

        lp = getLuckPerms()
    }

    private fun getJDA(): JDA? {
        val token = getDiscordToken(auth) ?: return null
        return getJDA(
            token,
            GatewayIntent.GUILD_MEMBERS,
            GatewayIntent.GUILD_MESSAGES,
            GatewayIntent.GUILD_MESSAGE_REACTIONS,
            GatewayIntent.GUILD_MESSAGE_TYPING,
            GatewayIntent.MESSAGE_CONTENT
        )
    }

    fun getLuckPerms(): LuckPerms? {
        val registration =
            runCatching { Bukkit.getServicesManager().getRegistration(LuckPerms::class.java) }.getOrNull()
        return registration?.provider
    }

    fun sendDiscordMessage(message: String, channel: String = "minecraft") {
        val channel = channels[channel] ?: return
        channel.sendMessage(message).queue()
    }

    fun sendEmbed(embed: MessageEmbed, vararg other: MessageEmbed, channel: String = "minecraft") {
        val channel = channels[channel] ?: return
        channel.sendMessageEmbeds(embed, *other).queue()
    }

    fun embed(content: String, color: Int, iconUrl: String? = null) = EmbedBuilder().apply {
        setColor(color)
        setAuthor(content, null, iconUrl)
    }.build()

    private val legacyWarpsFolder = File("warps")
    fun loadLegacyWarps(): MutableList<LegacyWarp> {
        val warps = mutableListOf<LegacyWarp>()
        val warpFiles = legacyWarpsFolder.listFiles {
            it.isFile && it.name.endsWith(".json")
        } ?: return mutableListOf()
        for (file in warpFiles) {
            val warp = getLegacyWarp(file.name.substringBeforeLast('.')) ?: continue
            warps += warp
        }
        return warps
    }

    fun getLegacyWarp(name: String): LegacyWarp? {
        val file = legacyWarpsFolder.resolve("$name.json")
        if (!file.exists()) return null
        val config = FoxConfig(file)
        val name = config.getString("name") ?: return null
        val world = config.getString("world")?.let { getLegacyWorld(it) } ?: return null
        val coordinates = config.getDoubleList("coordinates").ifEmpty { return null }
        val direction = config.getDoubleList("direction").ifEmpty { return null }
        val location = Location(
            world,
            coordinates[0],
            coordinates[1],
            coordinates[2],
            direction[0].toFloat(),
            direction[1].toFloat()
        )
        return LegacyWarp(name, location)
    }

    /**
     * @return true if replaced
     */
    fun setLegacyWarp(warp: LegacyWarp): Boolean {
        val file = legacyWarpsFolder.resolve("$name.json")
        val config = FoxConfig(file)
        config.autosave = false
        config.set("name", warp.name)
        config.set("world", getLegacyWorld(warp.location.world.legacyName))
        config.set("coordinates", listOf(warp.location.x, warp.location.y, warp.location.z))
        config.set("direction", listOf(warp.location.yaw, warp.location.pitch))
        config.save()
        return file.exists()
    }

    /**
     * @return true if deleted
     */
    fun deleteLegacyWarp(warpName: String): Boolean {
        val file = legacyWarpsFolder.resolve("${warpName}.json")
        return file.delete()
    }

    override fun unload() {
        if (!this::mainDataSource.isInitialized) return
        mainDataSource.close()
    }

    override fun registerConfigs() {
        auth = registerConfig("auth")
    }

    override fun registerCommands() {
        registerCommand(WalletCommand(this))
        registerCommand(TradeCommand(this))
        registerCommand(MarketCommand(this))
        registerCommand(HomeCommand(this))
        registerCommand(HomesCommand(this))
        registerCommand(SetHomeCommand(this))
        registerCommand(DelHomeCommand(this))
        registerCommand(UserHomeCommand(this))
        registerCommand(UserHomesCommand(this))
        registerCommand(TokenCommand(this))
        registerCommand(PayCommand(this))
        registerCommand(SettingsCommand(this))
        registerCommand(PaletteCommand(this))
        registerCommand(PalettesCommand(this))
        registerCommand(ChangelogCommand)
        registerCommand(AliasCommand)
        registerCommand(AliasesCommand)
//        registerCommand(TestCommand(this))
    }

    override fun onCrash() {
        server.shutdown()
    }

    override fun registerEvents() {
        registerEventListener(BlueFoxListener())
    }

}
