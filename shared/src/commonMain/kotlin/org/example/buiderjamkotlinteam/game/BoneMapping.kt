package org.example.buiderjamkotlinteam.game

internal data class LegBones(val thigh: Int, val shin: Int, val ankle: Int, val toes: Int?)

internal class BoneMapping(names: Map<String, Int>) {
    private val canonical = names.entries.associate { (name, entity) ->
        normalizedName(name) to entity
    }

    val left = leg("left", "l")
    val right = leg("right", "r")
    val pelvis = canonical["hips"] ?: canonical["hip"] ?: canonical["pelvis"]

    private fun leg(side: String, prefix: String): LegBones? {
        val thigh = canonical["${side}upleg"] ?: canonical["${prefix}thigh"] ?: return null
        val shin = canonical["${side}leg"] ?: canonical["${prefix}calf"] ?: return null
        val ankle = canonical["${side}foot"] ?: canonical["${prefix}foot"] ?: return null
        val toes = canonical["${side}toebase"] ?: canonical["${prefix}ball"]
        return LegBones(thigh, shin, ankle, toes)
    }

    private fun normalizedName(name: String): String = name.substringAfterLast(':')
        .replace(TRAILING_INDEX, "").lowercase().filter(Char::isLetterOrDigit)

    private companion object {
        val TRAILING_INDEX = Regex("_\\d+$")
    }
}
