package co.akoot.plugins.bluefox.util

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.jar.JarFile
import kotlin.io.path.exists

object IOUtil {

    /**
     * Extract a file from the jar (located in src/main/resources)
     * @param loader A class loader. When using this function from another jar, it needs that class loader. Can be
     * any class inside the jar you want to extract from.
     * @param source The source path from within the jar (src/main/resources/[source]).
     * @param dest The destination of the extracted file.
     * @param overwrite To overwrite or not to overwrite.
     * @return Whether the file was successfully extracted
     */
    fun extractFile(loader: ClassLoader, source: String, dest: Path, overwrite: Boolean = false): Boolean {
        val exists: Boolean = dest.exists()
        return try {
            if (overwrite || !exists) {
                if (!exists) dest.parent.toFile().mkdirs()
                val stream = loader.getResourceAsStream(source) ?: return false
                Files.copy(stream, dest, StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Checks whether a jar file contains a file within it
     * @param jarPath The path to the jar file
     * @param fileName The name of the file to look for in the jar file
     * @return Whether the specified file exists within the jar file
     */
    fun jarContainsFile(jarPath: String, fileName: String): Boolean {
        val jarFile = JarFile(File(jarPath))
        jarFile.use {
            return it.getJarEntry(fileName) != null
        }
    }

    fun downloadFile(url: String, destination: File) {
        destination.parentFile?.mkdirs()

        val connection = URI(url).toURL().openConnection().apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }

        connection.getInputStream().use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }

    fun getBytes(url: String): ByteArray? {
        return try {
            URI(url).toURL().openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }.getInputStream().readBytes()
        } catch (_: Exception) {
            null
        }
    }
}