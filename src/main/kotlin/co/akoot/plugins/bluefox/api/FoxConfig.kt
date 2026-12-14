package co.akoot.plugins.bluefox.api

import co.akoot.plugins.bluefox.api.events.FoxConfigAppendToListEvent
import co.akoot.plugins.bluefox.api.events.FoxConfigRemoveFromListEvent
import co.akoot.plugins.bluefox.api.events.FoxConfigSetEvent
import co.akoot.plugins.bluefox.util.sync
import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory
import com.typesafe.config.ConfigRenderOptions
import com.typesafe.config.ConfigValueFactory
import org.bukkit.Bukkit
import org.bukkit.Location
import java.io.File
import java.util.*

class FoxConfig(val file: File) {

    companion object {
        fun fromPlugin(plugin: FoxPlugin, name: String = "settings"): FoxConfig {
            return FoxConfig(File("plugins", plugin.name).resolve("$name.conf"))
        }
    }

    var config = ConfigFactory.parseFile(file)
    val conf: Config get() = config
    private val options = ConfigRenderOptions.concise().setFormatted(true)
    var autoload = true
    var autosave = true
    var onLoad: ((FoxConfig) -> Unit)? = null

    /**
     * Loads the config file into memory
     */
    fun load() {
        config = ConfigFactory.parseFile(file)
    }

    /**
     * Unloads the config file by setting it to an empty config
     */
    fun unload() {
        config = ConfigFactory.empty()
    }

    /**
     * Loads the config file into memory
     * (Semantics WIN!)
     */
    fun reload() {
        load()
        onLoad?.invoke(this)
    }

    /**
     * Saves the config in memory to the config file
     */
    fun save() {
        file.parentFile.mkdirs()
        file.createNewFile()
        file.writeText(config.root().render(options))
    }

    fun save(block: FoxConfig.() -> Unit) {
        val wasAutosave = autosave
        autosave = false
        block()
        autosave = wasAutosave
        save()
    }

    fun load(block: FoxConfig.() -> Unit) {
        load()
        block()
    }

    fun set(path: String, value: Any?, forceNull: Boolean = false) {
        sync { FoxConfigSetEvent(this, path, value).fire() }
        config = if (!forceNull && value == null) {
            config.withoutPath(path)
        } else {
            config.withValue(path, ConfigValueFactory.fromAnyRef(value))
        }
        if (autosave) save()
    }

    fun getKeys(path: String? = null): MutableSet<String> {
        if (autoload) load()
        return if (path == null) config.root().keys
        else runCatching { config.getConfig(path)?.root()?.keys ?: mutableSetOf() }.getOrNull() ?: mutableSetOf()
    }

    // Generic function for single values
    private inline fun <reified T> get(path: String, getter: (Config, String) -> T): T? {
        if (autoload) load()
        return runCatching { getter(config, path) }.getOrNull()
    }

    // Generic function for list values
    private inline fun <reified T> getList(path: String, getter: (Config, String) -> List<T>): List<T> {
        if (autoload) load()
        return runCatching { getter(config, path) }.getOrDefault(emptyList())
    }

    // Getters for Enums
    inline fun <reified E : Enum<E>> getEnum(path: String): E? {
        if (autoload) load()
        return getString(path)?.uppercase()?.runCatching { enumValueOf<E>(this) }?.getOrNull()
    }

    inline fun <reified E : Enum<E>> getEnumList(path: String): List<E> {
        if (autoload) load()
        return getStringList(path).mapNotNull { it.uppercase().runCatching { enumValueOf<E>(this) }.getOrNull() }
    }

    // Getters for everything else
    fun getString(path: String) = get(path, Config::getString)
    fun getStringList(path: String) = getList(path, Config::getStringList)

    fun getLong(path: String) = get(path, Config::getLong)
    fun getLongList(path: String) = getList(path, Config::getLongList)

    fun getInt(path: String) = get(path, Config::getInt)
    fun getIntList(path: String) = getList(path, Config::getIntList)

    fun getDouble(path: String) = get(path, Config::getDouble)
    fun getDoubleList(path: String) = getList(path, Config::getDoubleList)

    fun getBoolean(path: String) = get(path, Config::getBoolean)
    fun getBooleanList(path: String) = getList(path, Config::getBooleanList)

    fun getUUID(path: String) = get(path, Config::getString)?.let { UUID.fromString(it) }
    fun getUUIDList(path: String) = getList(path, Config::getStringList).map { UUID.fromString(it) }

    fun getLocation(path: String): Location? {
        val world = getString("$path.world")?.let { Bukkit.getWorld(it) } ?: return null
        val coordinates = getDoubleList("$path.xyz")
        val target = getDoubleList("$path.target")
        if (coordinates.size != 3) return null
        return if (target.size != 2) Location(world, coordinates[0], coordinates[1], coordinates[2])
        else Location(world, coordinates[0], coordinates[1], coordinates[2], target[0].toFloat(), target[1].toFloat())
    }

    fun getLocationList(path: String): List<Location> {
        val list = runCatching { config.getConfigList(path) }.getOrNull() ?: return emptyList()
        return list.mapNotNull { entry ->
            val world = entry.getString("world")?.let { Bukkit.getWorld(it) } ?: return@mapNotNull null

            val coordinates = entry.getDoubleList("xyz")
            val target = if (entry.hasPath("target")) entry.getDoubleList("target") else emptyList()

            if (coordinates.size != 3) return@mapNotNull null

            if (target.size == 2) {
                Location(
                    world,
                    coordinates[0],
                    coordinates[1],
                    coordinates[2],
                    target[0].toFloat(),
                    target[1].toFloat()
                )
            } else {
                Location(
                    world,
                    coordinates[0],
                    coordinates[1],
                    coordinates[2]
                )
            }
        }
    }

    fun setLocationList(path: String, locations: List<Location>) {
        val list = locations.map { loc ->
            ConfigValueFactory.fromMap(
                mapOf(
                    "world" to loc.world.name,
                    "xyz" to listOf(loc.x, loc.y, loc.z),
                    "target" to listOf(loc.yaw.toDouble(), loc.pitch.toDouble())
                )
            )
        }

        config = config.withValue(path, ConfigValueFactory.fromIterable(list))
    }

    fun getWarp(path: String): Warp? {
        val location = getLocation("$path.location") ?: return null
        val name = getString("$path.name")
        val author = getUUID("$path.author")
        val description = getString("$path.description")
        val visibility = getString("$path.visibility")?.let { Visibility.valueOf(it.uppercase()) }
        val id = path.substring(path.lastIndexOf(".").coerceAtLeast(0))
        return Warp(id, name, description, author, location, visibility)
    }

    fun setWarp(path: String, warp: Warp) {
        set("$path.name", warp.name)
        set("$path.description", warp.description)
        set("$path.author", warp.author)
        set("$path.visibility", warp.visibility?.name?.lowercase())
        setLocation("$path.location", warp.location)
    }

    inline fun <reified T : Any> append(path: String, item: T) {
        FoxConfigAppendToListEvent(this, path, item).fire() ?: return
        val list = when (T::class) {
            UUID::class -> getUUIDList(path)
            Long::class -> getLongList(path)
            Int::class -> getIntList(path)
            Double::class -> getDoubleList(path)
            Boolean::class -> getBooleanList(path)
            else -> getStringList(path)
        } as List<*>
        set(path, list + item)
    }

    inline fun <reified T : Any> remove(path: String, item: T) {
        FoxConfigRemoveFromListEvent(this, path, item).fire() ?: return
        val list = when (T::class) {
            UUID::class -> getUUIDList(path)
            Long::class -> getLongList(path)
            Int::class -> getIntList(path)
            Double::class -> getDoubleList(path)
            Boolean::class -> getBooleanList(path)
            else -> getStringList(path)
        } as List<T>
        set(path, list - item)
    }

    fun setLocation(path: String, location: Location?) {
        set("$path.world", location?.world?.name)
        set("$path.xyz", listOf(location?.x, location?.y, location?.z))
        set("$path.target", listOf(location?.pitch, location?.yaw))
    }

    fun increment(path: String, amount: Long = 1, max: Long = Long.MAX_VALUE) {
        val value = getLong(path) ?: 0
        set(path, (value + amount).coerceAtMost(max))
    }

    fun increment(path: String, amount: Int = 1, max: Int = Int.MAX_VALUE) {
        val value = getInt(path) ?: 0
        set(path, (value + amount).coerceAtMost(max))
    }

    fun increment(path: String, amount: Double = .01, max: Double = Double.MAX_VALUE) {
        val value = getDouble(path) ?: 0.0
        set(path, (value + amount).coerceAtMost(max))
    }

    fun decrement(path: String, amount: Long = 1, min: Long = 0) {
        val value = getLong(path) ?: 0
        set(path, (value - amount).coerceAtLeast(min))
    }

    fun decrement(path: String, amount: Int = 1, min: Int = 0) {
        val value = getInt(path) ?: 0
        set(path, (value - amount).coerceAtLeast(min))
    }

    fun decrement(path: String, amount: Double = .01, min: Double = 0.0) {
        val value = getDouble(path) ?: 0.0
        set(path, (value - amount).coerceAtLeast(min))
    }
}
