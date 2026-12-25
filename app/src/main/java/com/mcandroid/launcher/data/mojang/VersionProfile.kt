package com.mcandroid.launcher.data.mojang

import org.json.JSONObject

/** Удалённый артефакт библиотеки (maven-путь + URL + SHA-1). */
data class RemoteArtifact(
    val path: String,
    val url: String,
    val sha1: String?,
    val size: Long
)

/** Условие OS в правиле (os.name / os.arch / os.version как регулярное выражение). */
data class OsCondition(
    val name: String?,
    val arch: String?,
    val version: String?
)

/** Правило фильтрации библиотеки (allow/disallow + условия OS/фич). */
data class Rule(
    val action: String,
    val os: OsCondition?,
    val features: Map<String, Boolean>?
)

/** Библиотека из JSON-профиля версии. */
data class Library(
    val name: String,
    val rules: List<Rule>,
    val natives: Map<String, String>,
    val artifact: RemoteArtifact?,
    val classifiers: Map<String, RemoteArtifact>,
    val mavenUrlBase: String?
)

/** Ссылка на индекс ресурсов (asset index). */
data class AssetIndexRef(
    val id: String,
    val url: String,
    val sha1: String?,
    val size: Long,
    val totalSize: Long
)

/** Ссылка на client.jar. */
data class ClientDownload(
    val url: String,
    val sha1: String?,
    val size: Long
)

/** Конфиг логирования (log4j), скачиваемый отдельно. */
data class LoggingFile(
    val id: String,
    val url: String,
    val sha1: String?,
    val size: Long,
    /** Аргумент JVM из секции logging.client (например -Dlog4j.configurationFile=...). */
    val argument: String?
)

/** Элемент массива arguments: простая строка или условное значение. */
sealed interface ArgumentElement {

    /** Обычный аргумент (строка). */
    data class Plain(val value: String) : ArgumentElement

    /** Условный аргумент: значение применяется, если правила разрешают. */
    data class Conditional(val rules: List<Rule>, val values: List<String>) : ArgumentElement
}

/** Разобранный JSON-профиль версии — всё, что нужно установщику и запуску. */
data class VersionProfile(
    val id: String,
    val type: String,
    val mainClass: String,
    val assets: String?,
    val assetIndex: AssetIndexRef?,
    val client: ClientDownload?,
    val libraries: List<Library>,
    val javaVersionMajor: Int?,
    val logging: LoggingFile?,
    /** arguments.game (модерн) — условные и простые аргументы главного класса. */
    val gameArguments: List<ArgumentElement>,
    /** arguments.jvm (модерн) — опции JVM из профиля. */
    val jvmArguments: List<ArgumentElement>,
    /** Старый формат (до1.13): одна строка с плейсхолдерами. */
    val minecraftArguments: String?
)

object VersionProfileParser {

    fun parse(raw: String): VersionProfile {
        val root = JSONObject(raw)

        val client = root.optJSONObject("downloads")?.optJSONObject("client")?.let { c ->
            ClientDownload(
                url = c.getString("url"),
                sha1 = c.optString("sha1").takeIf { it.isNotEmpty() },
                size = c.optLong("size", 0L)
            )
        }

        val assetIndex = root.optJSONObject("assetIndex")?.let { a ->
            AssetIndexRef(
                id = a.getString("id"),
                url = a.getString("url"),
                sha1 = a.optString("sha1").takeIf { it.isNotEmpty() },
                size = a.optLong("size", 0L),
                totalSize = a.optLong("totalSize", 0L)
            )
        }

        val javaVersion = root.optJSONObject("javaVersion")?.optInt("majorVersion")

        val loggingClient = root.optJSONObject("logging")?.optJSONObject("client")
        val logging = loggingClient?.optJSONObject("file")?.let { f ->
            LoggingFile(
                id = f.getString("id"),
                url = f.getString("url"),
                sha1 = f.optString("sha1").takeIf { it.isNotEmpty() },
                size = f.optLong("size", 0L),
                argument = loggingClient.optString("argument").takeIf { it.isNotEmpty() }
            )
        }

        val librariesArray = root.optJSONArray("libraries")
        val libraries = ArrayList<Library>(librariesArray?.length() ?: 0)
        if (librariesArray != null) {
            for (i in 0 until librariesArray.length()) {
                libraries += parseLibrary(librariesArray.getJSONObject(i))
            }
        }

        val arguments = root.optJSONObject("arguments")
        val gameArguments = arguments?.optJSONArray("game")?.let { parseArgumentList(it) }
            ?: emptyList()
        val jvmArguments = arguments?.optJSONArray("jvm")?.let { parseArgumentList(it) }
            ?: emptyList()
        val minecraftArguments = root.optString("minecraftArguments")
            .takeIf { it.isNotEmpty() }

        return VersionProfile(
            id = root.getString("id"),
            type = root.optString("type", "release"),
            mainClass = root.getString("mainClass"),
            assets = root.optString("assets").takeIf { it.isNotEmpty() },
            assetIndex = assetIndex,
            client = client,
            libraries = libraries,
            javaVersionMajor = javaVersion,
            logging = logging,
            gameArguments = gameArguments,
            jvmArguments = jvmArguments,
            minecraftArguments = minecraftArguments
        )
    }

    /** Список аргументов: строки или объекты {rules, value}. */
    private fun parseArgumentList(array: org.json.JSONArray): List<ArgumentElement> {
        val result = ArrayList<ArgumentElement>(array.length())
        for (i in 0 until array.length()) {
            when (val element = array.get(i)) {
                is String -> result += ArgumentElement.Plain(element)

                is JSONObject -> {
                    val rules = element.optJSONArray("rules")?.let { parseRulesArray(it) }
                        ?: emptyList()
                    val value = element.get("value")
                    val values = when (value) {
                        is String -> listOf(value)
                        is org.json.JSONArray -> (0 until value.length())
                            .map { value.getString(it) }

                        else -> throw IllegalArgumentException(
                            "Некорректное поле value в аргументе №$i"
                        )
                    }
                    result += ArgumentElement.Conditional(rules = rules, values = values)
                }

                else -> throw IllegalArgumentException(
                    "Неизвестный тип элемента аргументов №$i: $element"
                )
            }
        }
        return result
    }

    private fun parseLibrary(obj: JSONObject): Library {
        val name = obj.getString("name")

        val rules = obj.optJSONArray("rules")?.let { parseRulesArray(it) } ?: emptyList()

        val natives = HashMap<String, String>()
        val nativesObj = obj.optJSONObject("natives")
        if (nativesObj != null) {
            val keys = nativesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                natives[key] = nativesObj.getString(key)
            }
        }

        val downloads = obj.optJSONObject("downloads")
        val artifact = downloads?.optJSONObject("artifact")?.let { a ->
            RemoteArtifact(
                path = a.getString("path"),
                url = a.optString("url").takeIf { it.isNotEmpty() } ?: "",
                sha1 = a.optString("sha1").takeIf { it.isNotEmpty() },
                size = a.optLong("size", 0L)
            )
        } ?: RemoteArtifact(
            path = mavenPathFromName(name),
            url = "",
            sha1 = null,
            size = 0L
        )

        val classifiers = HashMap<String, RemoteArtifact>()
        val classifiersObj = downloads?.optJSONObject("classifiers")
        if (classifiersObj != null) {
            val keys = classifiersObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val c = classifiersObj.getJSONObject(key)
                classifiers[key] = RemoteArtifact(
                    path = c.getString("path"),
                    url = c.optString("url").takeIf { it.isNotEmpty() } ?: "",
                    sha1 = c.optString("sha1").takeIf { it.isNotEmpty() },
                    size = c.optLong("size", 0L)
                )
            }
        }

        val mavenBase = obj.optString("url").takeIf { it.isNotEmpty() }

        return Library(
            name = name,
            rules = rules,
            natives = natives,
            artifact = artifact,
            classifiers = classifiers,
            mavenUrlBase = mavenBase
        )
    }

    /** Разбор массива rules (os + features), общий для библиотек и аргументов. */
    private fun parseRulesArray(rulesArray: org.json.JSONArray): List<Rule> {
        val rules = ArrayList<Rule>(rulesArray.length())
        for (i in 0 until rulesArray.length()) {
            val r = rulesArray.getJSONObject(i)
            val os = r.optJSONObject("os")?.let { o ->
                OsCondition(
                    name = o.optString("name").takeIf { it.isNotEmpty() },
                    arch = o.optString("arch").takeIf { it.isNotEmpty() },
                    version = o.optString("version").takeIf { it.isNotEmpty() }
                )
            }
            val featuresObj = r.optJSONObject("features")
            val features = if (featuresObj != null) {
                val map = HashMap<String, Boolean>()
                val keys = featuresObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = featuresObj.getBoolean(key)
                }
                map
            } else {
                null
            }
            rules += Rule(action = r.getString("action"), os = os, features = features)
        }
        return rules
    }

    /**
     * Преобразует maven-координату "group:artifact:version[:classifier][@ext]"
     * в путь файла: "group/artifact/version/artifact-version[-classifier].ext".
     */
    fun mavenPathFromName(name: String): String {
        var coordinate = name
        var extension = "jar"
        val at = coordinate.indexOf('@')
        if (at >= 0) {
            extension = coordinate.substring(at + 1)
            coordinate = coordinate.substring(0, at)
        }
        val parts = coordinate.split(':')
        require(parts.size >= 3) { "Некорректная maven-координата: $name" }
        val group = parts[0]
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3)
        val base = "${group.replace('.', '/')}/$artifact/$version/$artifact-$version"
        val suffix = if (classifier.isNullOrEmpty()) "" else "-$classifier"
        return "$base$suffix.$extension"
    }
}
