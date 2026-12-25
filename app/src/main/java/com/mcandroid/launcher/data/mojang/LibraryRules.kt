package com.mcandroid.launcher.data.mojang

/**
 * Движок правил Mojang (os.name / os.arch / os.version + features).
 *
 * Семантика Mojang: при наличии списка правил базовое состояние — запрет;
 * последнее подходящее правило определяет исход. Без правил библиотека разрешена.
 *
 * Целевая среда — Android (AArch64): os.name="linux", os.arch="aarch64".
 */
object LibraryRules {

    const val OS_NAME = "linux"
    const val OS_ARCH = "aarch64"

    /** Фичи, недоступные в нашем лаунчере: считаем их false. */
    val DEFAULT_FEATURES: Map<String, Boolean> = emptyMap()

    fun isAllowed(
        library: Library,
        features: Map<String, Boolean> = DEFAULT_FEATURES
    ): Boolean = isAllowed(library.rules, features)

    /** Тот же движок правил — для условных аргументов запуска. */
    fun isAllowed(
        rules: List<Rule>,
        features: Map<String, Boolean> = DEFAULT_FEATURES
    ): Boolean {
        if (rules.isEmpty()) return true
        var allowed = false
        for (rule in rules) {
            if (osMatches(rule.os) && featuresMatches(rule.features, features)) {
                allowed = rule.action == "allow"
            }
        }
        return allowed
    }

    /** Выбирает классификатор нативной библиотеки для текущей ОС (например, "natives-linux"). */
    fun selectNativeClassifier(library: Library): String? {
        val template = library.natives[OS_NAME] ?: return null
        val arch = when (OS_ARCH) {
            "aarch64" -> "arm64"
            "x86_64" -> "x86_64"
            else -> OS_ARCH
        }
        return template.replace("\${arch}", arch)
    }

    private fun osMatches(condition: OsCondition?): Boolean {
        if (condition == null) return true
        val name = condition.name
        if (name != null && !name.equals(OS_NAME, ignoreCase = true)) return false
        val arch = condition.arch
        if (arch != null && !arch.equals(OS_ARCH, ignoreCase = true)) return false
        val version = condition.version
        if (version != null) {
            val hostVersion = System.getProperty("os.version") ?: ""
            val regex = runCatching { Regex(version) }.getOrNull() ?: return false
            if (!regex.containsMatchIn(hostVersion)) return false
        }
        return true
    }

    private fun featuresMatches(
        required: Map<String, Boolean>?,
        actual: Map<String, Boolean>
    ): Boolean {
        if (required == null) return true
        for ((key, expected) in required) {
            val value = actual[key] ?: false
            if (value != expected) return false
        }
        return true
    }
}
