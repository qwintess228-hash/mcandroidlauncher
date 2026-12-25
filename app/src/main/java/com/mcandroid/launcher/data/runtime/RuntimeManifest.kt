package com.mcandroid.launcher.data.runtime

import org.json.JSONObject

/** Компонент рантайма из remote-манифеста. */
data class RuntimeComponent(
    val id: String,
    val kind: Kind,
    val javaVersion: Int?,
    val file: String,
    val sha1: String,
    val size: Long
) {
    enum class Kind {
        /** Распаковывается в components/<id>/ — домашний каталог JRE. */
        JRE,

        /** Распаковывается в components/<id>/ — каталог .so-библиотек. */
        NATIVE
    }
}

/** Манифест runtimes.json. */
data class RuntimeManifest(
    val schema: Int,
    val components: List<RuntimeComponent>
) {
    fun component(id: String): RuntimeComponent? =
        components.firstOrNull { it.id == id }

    val nativeComponents: List<RuntimeComponent>
        get() = components.filter { it.kind == RuntimeComponent.Kind.NATIVE }

    /**
     * Подбор JRE под требуемую версию Java: точное совпадение,
     * иначе ближайшая большая, иначе максимальная установленная.
     */
    fun selectJre(requiredJavaVersion: Int): RuntimeComponent? {
        val jres = components
            .filter { it.kind == RuntimeComponent.Kind.JRE && it.javaVersion != null }
            .sortedBy { it.javaVersion }
        if (jres.isEmpty()) return null
        return jres.firstOrNull { it.javaVersion == requiredJavaVersion }
            ?: jres.firstOrNull { it.javaVersion!! > requiredJavaVersion }
            ?: jres.last()
    }
}

object RuntimeManifestParser {

    const val SCHEMA = 1

    fun parse(raw: String): RuntimeManifest {
        val root = JSONObject(raw)
        val schema = root.optInt("schema", SCHEMA)
        require(schema == SCHEMA) { "Неподдерживаемая схема манифеста рантаймов: $schema" }

        val array = root.getJSONArray("components")
        val components = ArrayList<RuntimeComponent>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val kindText = obj.getString("kind").lowercase()
            val kind = when (kindText) {
                "jre" -> RuntimeComponent.Kind.JRE
                "native" -> RuntimeComponent.Kind.NATIVE
                else -> throw IllegalArgumentException(
                    "Неизвестный тип компонента \"$kindText\" в рантайм-манифесте"
                )
            }
            val sha1 = obj.getString("sha1").lowercase()
            require(sha1.length == 40) {
                "Некорректный SHA-1 у компонента ${obj.getString("id")}"
            }
            components += RuntimeComponent(
                id = obj.getString("id"),
                kind = kind,
                javaVersion = if (obj.has("javaVersion")) obj.getInt("javaVersion") else null,
                file = obj.getString("file"),
                sha1 = sha1,
                size = obj.optLong("size", 0L)
            )
        }
        require(components.isNotEmpty()) { "Пустой манифест рантаймов" }
        return RuntimeManifest(schema = schema, components = components)
    }
}
